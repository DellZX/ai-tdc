package com.aitdc.runtime.chat;

import java.util.List;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import com.aitdc.model.ChatHistory;
import com.aitdc.service.chat.SessionEventService;

/**
 * 长会话历史压缩器。
 *
 * <p>当历史条数超过 {@link ChatHistoryCompactionProperties#getTriggerThreshold()} 时，
 * 把前 N 条历史用 LLM 压缩成摘要，保留最近 K 条原文。
 * 摘要缓存在 Redis（key=ai_tdc:chat:summary:{sessionId}），避免每轮重算。</p>
 *
 * <p>重新触发压缩的条件：自上次压缩后新增条数 >= {@link ChatHistoryCompactionProperties#getNewTurnsToRecompact()}。
 * 用 Redis 计数器 `ai_tdc:chat:summary:{sessionId}:count` 记录已压缩的原始历史条数，
 * 当前历史条数 - 已压缩条数 > triggerThreshold + newTurnsToRecompact 才重算。</p>
 *
 * <p>失败处理：压缩 LLM 调用失败时不影响主链路，直接返回 notCompacted 用原文继续。</p>
 *
 * @author ai-tdc
 * @date 2026-08-17
 */
@Service
public class ChatHistoryCompactor {

    private static final Logger log = LoggerFactory.getLogger(ChatHistoryCompactor.class);

    private static final String SUMMARY_KEY_PREFIX = "ai_tdc:chat:summary:";
    private static final String COMPACTED_COUNT_KEY_PREFIX = "ai_tdc:chat:summary:compacted_count:";
    private static final long SUMMARY_TTL_HOURS = 72;

    private final ChatClient chatClient;
    private final ChatHistoryCompactionProperties properties;
    private final StringRedisTemplate redisTemplate;
    private final SessionEventService sessionEventService;

    public ChatHistoryCompactor(ChatClient chatClient,
                                ChatHistoryCompactionProperties properties,
                                StringRedisTemplate redisTemplate,
                                SessionEventService sessionEventService) {
        this.chatClient = chatClient;
        this.properties = properties;
        this.redisTemplate = redisTemplate;
        this.sessionEventService = sessionEventService;
    }

    /**
     * 按需压缩会话历史。
     *
     * @param sessionId 会话 id
     * @param history   原始历史（按时间正序，user/assistant 交替）
     * @param userId    用户 id（写事件用）
     * @param turnId    当前轮 id（写事件用）
     * @return 压缩结果，包含摘要 + 剩余原始历史
     */
    public CompactionResult compactIfNeeded(String sessionId, List<ChatHistory> history,
                                            Integer userId, String turnId) {
        if (history == null || history.isEmpty()) {
            return CompactionResult.notCompacted(history);
        }

        int totalSize = history.size();
        if (totalSize <= properties.getTriggerThreshold()) {
            return CompactionResult.notCompacted(history);
        }

        // 检查是否已存在摘要缓存，避免每轮重算
        String summaryKey = SUMMARY_KEY_PREFIX + sessionId;
        String countKey = COMPACTED_COUNT_KEY_PREFIX + sessionId;
        Integer compactedCount = readCompactedCount(countKey);
        // 自上次压缩后新增条数（=totalSize - 已压缩条数 - keepRecent 中的最近部分）
        // 简化判定：若已压缩条数 > 0 且 totalSize - compactedCount < newTurnsToRecompact，复用旧摘要
        if (compactedCount != null && compactedCount > 0) {
            int newMessages = totalSize - compactedCount - properties.getKeepRecent();
            if (newMessages < properties.getNewTurnsToRecompact()) {
                String cached = readCachedSummary(summaryKey);
                if (cached != null) {
                    List<ChatHistory> recent = sliceRecent(history, compactedCount);
                    return new CompactionResult(cached, recent, true, totalSize, compactedCount);
                }
            }
        }

        // 触发新一次压缩：取前 compactWindow 条做摘要
        int compactSize = Math.min(properties.getCompactWindow(), totalSize - properties.getKeepRecent());
        if (compactSize <= 0) {
            return CompactionResult.notCompacted(history);
        }

        List<ChatHistory> toCompact = history.subList(0, compactSize);
        List<ChatHistory> recent = new java.util.ArrayList<>(history.subList(compactSize, totalSize));

        try {
            String summary = callLlmSummarize(toCompact);
            if (summary == null || summary.isBlank()) {
                log.warn("LLM summary is empty, fallback to original history: sessionId={}", sessionId);
                return CompactionResult.notCompacted(history);
            }

            // 截断超长摘要
            if (summary.length() > properties.getSummaryMaxChars()) {
                summary = summary.substring(0, properties.getSummaryMaxChars()) + "...";
            }

            cacheSummary(summaryKey, countKey, compactSize, summary);
            sessionEventService.logHistoryCompaction(
                sessionId, turnId, userId, totalSize, compactSize, recent.size(), summary.length()
            );
            return new CompactionResult(summary, recent, true, totalSize, compactSize);
        } catch (Exception e) {
            log.warn("Compact history failed, fallback to original: sessionId={}, error={}",
                sessionId, e.getMessage());
            return CompactionResult.notCompacted(history);
        }
    }

    /**
     * 调用 LLM 生成历史摘要。
     * prompt 明确要求：保留关键事实、用户意图、已调用工具与结论；丢弃寒暄/重复内容。
     */
    private String callLlmSummarize(List<ChatHistory> toCompact) {
        StringBuilder dialog = new StringBuilder();
        for (ChatHistory item : toCompact) {
            if (item.getContent() == null || item.getContent().getText() == null) {
                continue;
            }
            String role = item.getRole() == null ? "unknown" : item.getRole();
            dialog.append(role).append(": ").append(item.getContent().getText()).append("\n");
        }

        String prompt = """
            请把以下多轮对话历史压缩为一段简洁摘要，要求：
            1. 保留用户的关键意图、提问主题、提到的人名/歌曲名/平台/数据指标
            2. 保留助手已调用工具得到的关键结论与数据点
            3. 丢弃寒暄、重复内容、过程性说明
            4. 不超过 300 字，用要点形式
            5. 直接输出摘要，不要加"摘要："等前缀

            对话历史：
            %s
            """.formatted(dialog);

        return chatClient.prompt().user(prompt).call().content();
    }

    private List<ChatHistory> sliceRecent(List<ChatHistory> history, int compactedCount) {
        if (compactedCount >= history.size()) {
            return List.of();
        }
        return new java.util.ArrayList<>(history.subList(compactedCount, history.size()));
    }

    private void cacheSummary(String summaryKey, String countKey, int compactedCount, String summary) {
        try {
            redisTemplate.opsForValue().set(summaryKey, summary, SUMMARY_TTL_HOURS, TimeUnit.HOURS);
            redisTemplate.opsForValue().set(countKey, String.valueOf(compactedCount),
                SUMMARY_TTL_HOURS, TimeUnit.HOURS);
        } catch (Exception e) {
            log.warn("Cache summary to Redis failed: {}", e.getMessage());
        }
    }

    private String readCachedSummary(String summaryKey) {
        try {
            return redisTemplate.opsForValue().get(summaryKey);
        } catch (Exception e) {
            log.warn("Read cached summary from Redis failed: {}", e.getMessage());
            return null;
        }
    }

    private Integer readCompactedCount(String countKey) {
        try {
            String value = redisTemplate.opsForValue().get(countKey);
            if (value == null || value.isBlank()) {
                return null;
            }
            return Integer.parseInt(value);
        } catch (Exception e) {
            log.warn("Read compacted count from Redis failed: {}", e.getMessage());
            return null;
        }
    }

    /**
     * 暴露配置供 ChatRuntimeExecutor 检查是否启用（单元测试/调试用）。
     */
    public ChatHistoryCompactionProperties getProperties() {
        return properties;
    }
}
