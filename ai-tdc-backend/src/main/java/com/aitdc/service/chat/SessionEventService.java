package com.aitdc.service.chat;

import java.util.LinkedHashMap;
import java.util.List;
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
        payload.put("latency_ms", metrics == null ? null : metrics.latencyMs());
        payload.put("preset", metrics == null ? null : metrics.presetName());
        logEvent(sessionId, turnId, userId, "assistant_message", payload);
    }

    public void logTurnFinished(String sessionId, String turnId, Integer userId,
                                String status, ChatExecutionMetrics metrics, String errorMessage) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("status", status);
        payload.put("preset", metrics == null ? null : metrics.presetName());
        payload.put("latency_ms", metrics == null ? null : metrics.latencyMs());
        payload.put("tool_call_count", metrics == null ? null : metrics.toolCallCount());
        payload.put("error_message", truncate(errorMessage, 1000));
        logEvent(sessionId, turnId, userId, "turn_finished", payload);
    }

    public List<AgentSessionEvent> listBySessionId(String sessionId, int limit) {
        return agentSessionEventMapper.selectBySessionId(sessionId, limit);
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
