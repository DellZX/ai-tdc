package com.aitdc.vo;

import java.time.LocalDateTime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aitdc.model.AgentSessionEvent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 会话事件轨迹 VO（供前端调试用）。
 *
 * <p>对应接口：GET /ai-tdc/chat/trace/{sessionId}
 * 字段命名遵循项目 snake_case 响应规范（Jackson 已全局配置 snake_case 序列化）。</p>
 *
 * @param id           事件 id
 * @param sessionId    会话 id
 * @param turnId       单轮 id
 * @param userId       用户 id
 * @param eventType    事件类型（turn_started / message_user / rag_retrieval / tool_call / tool_result / assistant_message / turn_finished / history_compaction 等）
 * @param eventPayload 事件载荷（已解析为 JsonNode，前端可直接读字段）
 * @param createdAt    创建时间
 */
public record SessionTraceVo(
        Long id,
        String sessionId,
        String turnId,
        Integer userId,
        String eventType,
        JsonNode eventPayload,
        LocalDateTime createdAt) {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final Logger log = LoggerFactory.getLogger(SessionTraceVo.class);

    public static SessionTraceVo from(AgentSessionEvent event) {
        if (event == null) {
            return null;
        }
        JsonNode payload = null;
        if (event.getEventPayload() != null && !event.getEventPayload().isBlank()) {
            try {
                payload = OBJECT_MAPPER.readTree(event.getEventPayload());
            } catch (Exception ignored) {
                // payload 不是合法 JSON 时返回 null，不影响其他字段
                log.warn("parse eventPayload failed,不影响主流程", ignored);
            }
        }
        return new SessionTraceVo(
            event.getId(),
            event.getSessionId(),
            event.getTurnId(),
            event.getUserId(),
            event.getEventType(),
            payload,
            event.getCreatedAt()
        );
    }
}
