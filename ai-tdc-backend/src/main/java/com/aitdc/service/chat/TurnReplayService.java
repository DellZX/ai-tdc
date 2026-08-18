package com.aitdc.service.chat;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.aitdc.vo.EventVo;
import com.aitdc.vo.TurnReplayResultVo;
import com.aitdc.model.AgentSessionEvent;
import com.aitdc.runtime.chat.ChatBlockingExecutionResult;
import com.aitdc.runtime.chat.ChatExecutionRequest;
import com.aitdc.runtime.chat.ChatRuntimeExecutor;
import com.aitdc.runtime.chat.ChatRuntimePreset;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 按 turnId 重放某次 turn，对比新旧回答差异。
 *
 * <p>核心流程：
 * <ol>
 *   <li>从事件表按 turnId 查全部事件（升序）</li>
 *   <li>从 {@code message_user} 事件取原始 message + kbIds</li>
 *   <li>从 {@code step_started} 事件取原始 preset</li>
 *   <li>从 {@code assistant_message} 事件取原始 answer</li>
 *   <li>构造 {@link ChatExecutionRequest}（preset 用 override 或原始 preset；sessionId/turnId 用新值避免污染原会话）</li>
 *   <li>调 {@link ChatRuntimeExecutor#execute} 跑一次，拿到新 answer</li>
 *   <li>对比新旧 answer，返回 {@link TurnReplayResultVo}</li>
 * </ol>
 *
 * <p>注意：重放不会写 chat_history，也不会写新的事件流，避免污染原会话。
 * 如果需要记录重放轨迹，可由调用方自行处理。</p>
 */
@Service
public class TurnReplayService {

    private static final Logger log = LoggerFactory.getLogger(TurnReplayService.class);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final SessionEventService sessionEventService;
    private final ChatRuntimeExecutor chatRuntimeExecutor;

    public TurnReplayService(SessionEventService sessionEventService,
                             ChatRuntimeExecutor chatRuntimeExecutor) {
        this.sessionEventService = sessionEventService;
        this.chatRuntimeExecutor = chatRuntimeExecutor;
    }

    /**
     * 按 turnId 重放。
     *
     * @param turnId          原 turn id
     * @param presetOverride  可选：覆盖原始 preset；为空则用原始 preset
     * @return 重放结果；若原 turn 事件不存在，返回 null
     */
    public TurnReplayResultVo replay(String turnId, String presetOverride) {
        // 阶段1: 查事件 (按 turnId 升序)
        List<AgentSessionEvent> events = sessionEventService.listByTurnId(turnId);
        if (events.isEmpty()) {
            return null;
        }

        // 阶段2: 从事件中解析原始 message、原始 preset、原始 answer
        String originalMessage = loadOriginalMessage(events);
        if (originalMessage == null) {
            log.warn("Replay failed: no message_user event found for turnId={}", turnId);
            return null;
        }
        String originalPreset = loadOriginalPreset(events);
        String originalAnswer = loadOriginalAnswer(events);

        // 阶段3: 决定重放使用的 preset; 构造执行请求 (sessionId/turnId 用新值避免污染原会话)
        String presetUsed = resolvePresetUsed(presetOverride, originalPreset);
        ChatExecutionRequest executionRequest = buildReplayRequest(originalMessage, presetUsed);

        // 阶段4: 执行重放, 统一包装异常为占位字符串
        long startedAt = System.currentTimeMillis();
        String replayedAnswer = executeReplay(executionRequest, turnId);
        long latencyMs = System.currentTimeMillis() - startedAt;

        // 阶段5: 组装重放结果 VO (对比 + 事件列表 + 元信息)
        return buildReplayResult(
            turnId, originalMessage, originalPreset, originalAnswer,
            replayedAnswer, latencyMs, presetUsed, events
        );
    }

    /**
     * 从事件流取原始用户 message。
     *
     * <p>优先从 message_user 事件取 message; 若缺失则 fallback 到 turn_started 事件。
     * (kb_ids 原代码中只解析未消费, 此处只返回 message)
     */
    private String loadOriginalMessage(List<AgentSessionEvent> events) {
        for (AgentSessionEvent event : events) {
            if ("message_user".equals(event.getEventType())) {
                JsonNode payload = parsePayload(event.getEventPayload());
                if (payload != null) {
                    return payload.path("message").asText(null);
                }
            }
        }
        // fallback: 从 turn_started 取 message
        for (AgentSessionEvent event : events) {
            if ("turn_started".equals(event.getEventType())) {
                JsonNode payload = parsePayload(event.getEventPayload());
                if (payload != null) {
                    return payload.path("message").asText(null);
                }
                break;
            }
        }
        return null;
    }

    /**
     * 从 step_started 事件取原始 preset (空白视为不存在)。
     */
    private String loadOriginalPreset(List<AgentSessionEvent> events) {
        for (AgentSessionEvent event : events) {
            if ("step_started".equals(event.getEventType())) {
                JsonNode payload = parsePayload(event.getEventPayload());
                if (payload != null) {
                    String preset = payload.path("preset").asText(null);
                    return (preset != null && preset.isBlank()) ? null : preset;
                }
                break;
            }
        }
        return null;
    }

    /**
     * 从 assistant_message 事件取原始回答。
     */
    private String loadOriginalAnswer(List<AgentSessionEvent> events) {
        for (AgentSessionEvent event : events) {
            if ("assistant_message".equals(event.getEventType())) {
                JsonNode payload = parsePayload(event.getEventPayload());
                if (payload != null) {
                    return payload.path("content").asText(null);
                }
                break;
            }
        }
        return null;
    }

    /**
     * 决定重放使用的 preset: override 优先 > 原始 preset > 默认 chat-standard。
     */
    private String resolvePresetUsed(String presetOverride, String originalPreset) {
        if (presetOverride != null && !presetOverride.isBlank()) {
            return presetOverride;
        }
        return originalPreset != null ? originalPreset : "chat-standard";
    }

    /**
     * 构造重放执行请求: sessionId/turnId 用新 UUID 避免污染原会话。
     */
    private ChatExecutionRequest buildReplayRequest(String originalMessage, String presetUsed) {
        String replaySessionId = "replay-" + UUID.randomUUID();
        String replayTurnId = "replay-" + UUID.randomUUID();
        ChatRuntimePreset preset = ChatRuntimePreset.of(presetUsed);
        return new ChatExecutionRequest(
            replaySessionId,
            replayTurnId,
            originalMessage,
            List.of(),
            null,
            null,
            null,
            null,
            null,
            preset
        );
    }

    /**
     * 执行重放, 异常统一包装为占位字符串避免中断主流程。
     */
    private String executeReplay(ChatExecutionRequest executionRequest, String turnId) {
        try {
            ChatBlockingExecutionResult result = chatRuntimeExecutor.execute(executionRequest);
            return result.content() == null ? "" : result.content();
        } catch (Exception e) {
            log.warn("Replay execution failed: turnId={}, error={}", turnId, e.getMessage());
            return "[replay_failed] " + e.getMessage();
        }
    }

    /**
     * 组装重放结果 VO: 一次性设置完所有字段 (对比 + 事件列表 + 元信息)。
     * replayTurnId 为回显专用的新 UUID (与执行请求内的 turnId 独立), 保留原行为。
     */
    private TurnReplayResultVo buildReplayResult(String turnId,
                                                 String originalMessage,
                                                 String originalPreset,
                                                 String originalAnswer,
                                                 String replayedAnswer,
                                                 long latencyMs,
                                                 String presetUsed,
                                                 List<AgentSessionEvent> events) {
        boolean identical = originalAnswer != null && originalAnswer.equals(replayedAnswer);
        String diffSummary = buildDiffSummary(originalAnswer, replayedAnswer);
        List<EventVo> eventVos = events.stream()
            .map(EventVo::from)
            .toList();
        return new TurnReplayResultVo(
            turnId,
            "replay-" + UUID.randomUUID(),
            originalMessage,
            originalPreset,
            originalAnswer,
            replayedAnswer,
            LocalDateTime.now(),
            latencyMs,
            presetUsed,
            eventVos,
            identical,
            diffSummary
        );
    }

    private JsonNode parsePayload(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return OBJECT_MAPPER.readTree(json);
        } catch (Exception e) {
            log.warn("Parse event payload failed: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private List<Long> parseLongList(JsonNode node) {
        if (node == null || !node.isArray() || node.isEmpty()) {
            return List.of();
        }
        try {
            return OBJECT_MAPPER.convertValue(node, List.class);
        } catch (Exception ignored) {
            // 转换 kb_ids 失败,不影响主流程
            log.warn("convert kb_ids failed,不影响主流程", ignored);
            return List.of();
        }
    }

    /**
     * 构建差异摘要：长度差 + 前 60 字符是否相同。
     */
    private String buildDiffSummary(String original, String replayed) {
        if (original == null && replayed == null) {
            return "两者均为空";
        }
        if (original == null) {
            return "原回答为空，新回答长度=" + replayed.length();
        }
        if (replayed == null) {
            return "新回答为空，原回答长度=" + original.length();
        }
        int lenDiff = replayed.length() - original.length();
        boolean prefixSame = original.length() >= 60 && replayed.length() >= 60
            ? original.substring(0, 60).equals(replayed.substring(0, 60))
            : original.equals(replayed);
        return String.format(Locale.ROOT, "长度差=%+d, 前60字符一致=%b", lenDiff, prefixSame);
    }
}
