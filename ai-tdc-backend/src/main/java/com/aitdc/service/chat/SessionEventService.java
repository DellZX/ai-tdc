package com.aitdc.service.chat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.aitdc.mapper.AgentSessionEventMapper;
import com.aitdc.model.AgentSessionEvent;
import com.aitdc.model.ToolCallRecord;
import com.aitdc.rag.RagRetrievalChunk;
import com.aitdc.rag.RagRetrievalResult;
import com.aitdc.runtime.chat.ChatExecutionMetrics;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 会话事件日志服务。
 *
 * <p>该服务只负责把关键运行轨迹追加写入事件表，不影响主链路返回。
 */
@Service
public class SessionEventService {

    private static final Logger log = LoggerFactory.getLogger(SessionEventService.class);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final String EVENT_TABLE_NAME = "ai_td_agent_session_event";
    private static final String CREATE_TABLE_SQL = """
        CREATE TABLE IF NOT EXISTS ai_td_agent_session_event (
            id            BIGSERIAL PRIMARY KEY,
            session_id    VARCHAR(128) NOT NULL,
            turn_id       VARCHAR(64) NOT NULL,
            user_id       BIGINT,
            event_type    VARCHAR(64) NOT NULL,
            event_payload JSONB NOT NULL,
            is_deleted    SMALLINT NOT NULL DEFAULT 0,
            created_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
            updated_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
        )
        """;
    private static final String CREATE_SESSION_INDEX_SQL = """
        CREATE INDEX IF NOT EXISTS idx_agent_session_event_session
            ON ai_td_agent_session_event (session_id, created_at)
        """;
    private static final String CREATE_TURN_INDEX_SQL = """
        CREATE INDEX IF NOT EXISTS idx_agent_session_event_turn
            ON ai_td_agent_session_event (turn_id, created_at)
        """;

    private final AgentSessionEventMapper agentSessionEventMapper;
    private final JdbcTemplate aiTdcJdbcTemplate;
    private final AtomicBoolean tableReady = new AtomicBoolean(false);

    public SessionEventService(AgentSessionEventMapper agentSessionEventMapper,
                               @Qualifier("aiTdcJdbcTemplate") JdbcTemplate aiTdcJdbcTemplate) {
        this.agentSessionEventMapper = agentSessionEventMapper;
        this.aiTdcJdbcTemplate = aiTdcJdbcTemplate;
    }

    public void logTurnStarted(String sessionId, String turnId, Integer userId, String message, List<Long> kbIds) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("message", truncate(message, 4000));
        payload.put("kb_ids", kbIds == null ? List.of() : kbIds);
        logEvent(sessionId, turnId, userId, "turn_started", payload);
    }

    public void logRequestHeader(String sessionId, String turnId, Integer userId,
                                 String userEmail, boolean hasBearerToken) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("user_email", userEmail);
        payload.put("has_bearer_token", hasBearerToken);
        logEvent(sessionId, turnId, userId, "request_header", payload);
    }

    public void logUserMessage(String sessionId, String turnId, Integer userId, String message, List<Long> kbIds) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("message", truncate(message, 4000));
        payload.put("kb_ids", kbIds == null ? List.of() : kbIds);
        logEvent(sessionId, turnId, userId, "message_user", payload);
    }

    /**
     * 记录 RAG 检索轨迹。
     *
     * <p>无论检索命中、未命中、失败都写一条事件，方便：
     * <ul>
     *   <li>排障：知道为什么这次回答没用上知识库</li>
     *   <li>评测：算 Recall@K、引用命中率</li>
     *   <li>回放：知道模型当时看到了哪些 chunk</li>
     * </ul>
     */
    public void logRagRetrieval(String sessionId, String turnId, Integer userId, RagRetrievalResult result) {
        if (result == null) {
            return;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("status", result.getErrorMessage() != null
            ? "error"
            : (result.hasContext() ? "hit" : "empty"));
        payload.put("error_message", truncate(result.getErrorMessage(), 1000));
        payload.put("chunk_count", result.getChunks().size());
        // 每条 chunk 只记元信息（fileName/chunkIndex/distance）+ 片段预览，避免事件表爆炸
        List<Map<String, Object>> chunkTraces = new java.util.ArrayList<>(result.getChunks().size());
        for (RagRetrievalChunk chunk : result.getChunks()) {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("file_name", chunk.getFileName());
            c.put("chunk_index", chunk.getChunkIndex());
            c.put("distance", chunk.getDistance());
            c.put("preview", truncate(chunk.getContent(), 200));
            chunkTraces.add(c);
        }
        payload.put("chunks", chunkTraces);
        logEvent(sessionId, turnId, userId, "rag_retrieval", payload);
    }

    public void logStepStarted(String sessionId, String turnId, Integer userId,
                               String presetName, int historySize, int toolCount) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("preset", presetName);
        payload.put("history_size", historySize);
        payload.put("tool_count", toolCount);
        logEvent(sessionId, turnId, userId, "step_started", payload);
    }

    public void logToolCall(String sessionId, String turnId, Integer userId, String toolName, String args) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tool_name", toolName);
        payload.put("args", truncate(args, 4000));
        logEvent(sessionId, turnId, userId, "tool_call", payload);
    }

    public void logToolResult(String sessionId, String turnId, Integer userId, String toolName,
                              String status, String result, Long durationMs, String errorMessage) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tool_name", toolName);
        payload.put("status", status);
        payload.put("result", truncate(result, 2000));
        payload.put("duration_ms", durationMs);
        payload.put("error_message", truncate(errorMessage, 1000));
        logEvent(sessionId, turnId, userId, "tool_result", payload);
    }

    public void logAssistantMessage(String sessionId, String turnId, Integer userId, String content,
                                    List<ToolCallRecord> toolCalls, ChatExecutionMetrics metrics) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("content", truncate(content, 6000));
        payload.put("tool_call_count", toolCalls == null ? 0 : toolCalls.size());
        // 把工具调用明细结构化塞进 payload，便于前端调试面板按 turn 渲染工具调用链
        // 不依赖 tool_call/tool_result 事件回放，单条 assistant_message 即可还原完整调用轨迹
        payload.put("tool_call_records", buildToolCallRecords(toolCalls));
        payload.put("latency_ms", metrics == null ? null : metrics.latencyMs());
        payload.put("preset", metrics == null ? null : metrics.presetName());
        putModelTrace(payload, metrics);
        logEvent(sessionId, turnId, userId, "assistant_message", payload);
    }

    /**
     * 把 ToolCallRecord 列表转成 payload 中的结构化 JSON 节点。
     *
     * <p>每条记录字段：
     * <ul>
     *   <li>name：工具名</li>
     *   <li>args：入参 JSON（截断到 2000 字符，避免 payload 过大）</li>
     *   <li>result：返回结果（截断到 500 字符，完整结果在 mcp_tool_log 表）</li>
     *   <li>status：success / error / running</li>
     *   <li>duration_ms：耗时</li>
     * </ul>
     */
    private List<Map<String, Object>> buildToolCallRecords(List<ToolCallRecord> toolCalls) {
        if (toolCalls == null || toolCalls.isEmpty()) {
            return List.of();
        }
        List<Map<String, Object>> records = new ArrayList<>(toolCalls.size());
        for (ToolCallRecord record : toolCalls) {
            Map<String, Object> node = new LinkedHashMap<>();
            node.put("name", record.getName());
            node.put("args", truncate(record.getArgs(), 2000));
            node.put("result", truncate(record.getResult(), 500));
            node.put("status", record.getStatus());
            node.put("duration_ms", record.getDurationMs());
            records.add(node);
        }
        return records;
    }

    public void logTurnFinished(String sessionId, String turnId, Integer userId,
                                String status, ChatExecutionMetrics metrics, String errorMessage) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("status", status);
        payload.put("preset", metrics == null ? null : metrics.presetName());
        payload.put("latency_ms", metrics == null ? null : metrics.latencyMs());
        payload.put("tool_call_count", metrics == null ? null : metrics.toolCallCount());
        payload.put("error_message", truncate(resolveTurnFinishedError(status, metrics, errorMessage), 1000));
        putModelTrace(payload, metrics);
        logEvent(sessionId, turnId, userId, "turn_finished", payload);
    }

    /**
     * 收尾错误信息：finish_reason=length（max_tokens 截断）时显式标注。
     *
     * <p>finish_reason 已在 payload 里，但查事件表做事故归因时藏在结构化字段里不直观；
     * 命中 length 时把截断原因顶到 error_message，一查便知"回答戛然而止"的真实原因。
     * 调用方已给 errorMessage（error/cancelled 路径）时不覆盖。</p>
     */
    private static String resolveTurnFinishedError(String status, ChatExecutionMetrics metrics, String errorMessage) {
        if (errorMessage != null || metrics == null || metrics.finishReason() == null) {
            return errorMessage;
        }
        if (metrics.finishReason().toLowerCase(Locale.ROOT).contains("length")) {
            return "回答可能被 max_tokens 截断 (finish_reason=" + metrics.finishReason() + ")";
        }
        return null;
    }

    /**
     * 把模型调用元信息（A 方案）写入事件 payload，供排查截断(length)与思考超预算。
     *
     * <p>metrics 为 null 或对应字段缺失时略过，避免污染正常事件结构。</p>
     */
    private void putModelTrace(Map<String, Object> payload, ChatExecutionMetrics metrics) {
        if (metrics == null) {
            return;
        }
        payload.put("model", metrics.model());
        payload.put("thinking_enabled", metrics.thinkingEnabled());
        payload.put("finish_reason", metrics.finishReason());
        payload.put("prompt_tokens", metrics.promptTokens());
        payload.put("completion_tokens", metrics.completionTokens());
        payload.put("total_tokens", metrics.totalTokens());
    }

    /**
     * 记录长会话压缩事件。
     *
     * <p>触发时机：历史条数超过阈值，把前 N 条压成摘要。
     * payload 含原始条数、被压缩条数、剩余条数、摘要字符数，便于排查压缩是否生效。</p>
     */
    public void logHistoryCompaction(String sessionId, String turnId, Integer userId,
                                     int originalSize, int compactedSize, int remainingSize,
                                     int summaryLength) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("original_size", originalSize);
        payload.put("compacted_size", compactedSize);
        payload.put("remaining_size", remainingSize);
        payload.put("summary_length", summaryLength);
        logEvent(sessionId, turnId, userId, "history_compaction", payload);
    }

    /**
     * 记录「会话过长提醒」事件（超过 N 轮时写入，供前端/排查判断提醒是否触发）。
     */
    public void logConversationTooLong(String sessionId, String turnId, Integer userId, int turnCount) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("turn_count", turnCount);
        logEvent(sessionId, turnId, userId, "conversation_too_long", payload);
    }

    /**
     * 记录 grounding 数字溯源校验结果（turn 收尾时写入，非阻断指标）。
     *
     * @param result         溯源校验统计
     * @param intercepted    本轮是否发生过流中伪调用拦截（发生过时溯源口径为纠偏后的新回答）
     * @param fromOffset     溯源校验起点偏移（未纠偏为 0）
     */
    public void logGroundingCheck(String sessionId, String turnId, Integer userId,
                                  GroundingResult result, boolean intercepted, int fromOffset) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("checked_count", result.checkedCount());
        payload.put("small_suspicious_count", result.smallSuspiciousCount());
        payload.put("significant_suspicious_count", result.significantSuspiciousCount());
        payload.put("significant_samples", result.significantSamples());
        payload.put("intercepted", intercepted);
        payload.put("from_offset", fromOffset);
        logEvent(sessionId, turnId, userId, "grounding_check", payload);
    }

    /**
     * 记录编造防线动作事件（流中拦截/纠偏后泄漏/零调用疑似）。
     *
     * @param action        动作类型：intercepted_retry / pseudo_call_leaked / zero_call_suspected
     * @param matchedPhrase 命中的伪调用特征词（零调用疑似时为 null）
     * @param detail        补充说明（纠偏轮次、拦截位置等）
     */
    public void logFabricationGuard(String sessionId, String turnId, Integer userId,
                                    String action, String matchedPhrase, String detail) {
        logFabricationGuard(sessionId, turnId, userId, action, matchedPhrase, detail, null);
    }

    /**
     * 记录编造防线动作事件（带当次 attempt 的 finish_reason）。
     *
     * <p>2026-10-27 补充：收尾拦截（零调用/完成声称）发生在流正常 complete 之后，
     * 不带 finish_reason 就无法区分"模型正常收尾但编造"与"思考早停(length/截断)后编造"，
     * 事故归因缺一块证据。流中拦截时 finish_reason 尚未生成，传 null 即可。</p>
     *
     * @param action        动作类型：intercepted_retry / zero_call_suspected / completion_claim_intercepted_retry 等
     * @param matchedPhrase 命中的伪调用特征词（零调用疑似时为 null）
     * @param detail        补充说明（纠偏轮次、拦截位置等）
     * @param finishReason  当次模型 attempt 的 finish_reason（流中拦截时尚未生成，传 null）
     */
    public void logFabricationGuard(String sessionId, String turnId, Integer userId,
                                    String action, String matchedPhrase, String detail, String finishReason) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("action", action);
        payload.put("matched_phrase", matchedPhrase);
        payload.put("detail", truncate(detail, 1000));
        payload.put("finish_reason", finishReason);
        logEvent(sessionId, turnId, userId, "fabrication_guard", payload);
    }

    /**
     * 记录工具循环检测干预事件（AA 同指纹连击拦截 / AB 横跳硬打断 / 多样性盘点提示）。
     *
     * <p>与 fabrication_guard 同级可观测：落 ai_td_agent_session_event，
     * 自省报告与事故归因可统计拦截次数与命中工具。</p>
     *
     * @param action   动作类型：aa_blocked / ab_blocked / diversity_warned
     * @param toolName 命中检测的工具名
     * @param detail   补充说明（指纹连击长度、交替对、窗口指纹数等）
     */
    public void logLoopGuard(String sessionId, String turnId, Integer userId,
                             String action, String toolName, String detail) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("action", action);
        payload.put("tool_name", toolName);
        payload.put("detail", truncate(detail, 1000));
        logEvent(sessionId, turnId, userId, "loop_guard", payload);
    }

    public List<AgentSessionEvent> listBySessionId(String sessionId, int limit) {
        return agentSessionEventMapper.selectBySessionId(sessionId, limit);
    }

    /**
     * 按 turnId 查询全部事件，按时间升序返回，便于回放。
     */
    public List<AgentSessionEvent> listByTurnId(String turnId) {
        if (turnId == null || turnId.isBlank()) {
            return List.of();
        }
        return agentSessionEventMapper.selectByTurnId(turnId);
    }

    private void logEvent(String sessionId, String turnId, Integer userId,
                          String eventType, Map<String, Object> payload) {
        if (sessionId == null || sessionId.isBlank() || turnId == null || turnId.isBlank()) {
            return;
        }
        if (!ensureTableReady()) {
            return;
        }

        try {
            AgentSessionEvent record = new AgentSessionEvent();
            record.setSessionId(sessionId);
            record.setTurnId(turnId);
            record.setUserId(userId);
            record.setEventType(eventType);
            record.setEventPayload(OBJECT_MAPPER.writeValueAsString(payload));
            agentSessionEventMapper.insert(record);
        } catch (Exception error) {
            log.warn("Write session event failed: sessionId={}, turnId={}, eventType={}, error={}",
                sessionId, turnId, eventType, error.getMessage());
        }
    }

    private boolean ensureTableReady() {
        if (tableReady.get()) {
            return true;
        }

        try {
            Integer count = aiTdcJdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_name = ?",
                Integer.class,
                EVENT_TABLE_NAME
            );
            if (count == null || count == 0) {
                aiTdcJdbcTemplate.execute(CREATE_TABLE_SQL);
            }
            aiTdcJdbcTemplate.execute(CREATE_SESSION_INDEX_SQL);
            aiTdcJdbcTemplate.execute(CREATE_TURN_INDEX_SQL);
            tableReady.set(true);
            return true;
        } catch (Exception error) {
            log.warn("Init session event table failed: {}", error.getMessage());
            return false;
        }
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength) + "...";
    }
}
