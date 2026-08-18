package com.aitdc.vo;

import java.time.LocalDateTime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aitdc.model.AgentSessionEvent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 事件轻量 VO:只保留前端展示需要的字段,避免直接序列化 AgentSessionEvent 实体。
 *
 * @param eventType    事件类型
 * @param eventPayload 事件负载(JSON 节点)
 * @param createdAt    创建时间
 */
public record EventVo(
        String eventType,
        JsonNode eventPayload,
        LocalDateTime createdAt) {

    /** 用于解析事件 payload 字符串为 JsonNode 的 ObjectMapper。 */
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final Logger log = LoggerFactory.getLogger(EventVo.class);

    /**
     * 从实体构造 VO。
     *
     * @param event 实体事件,可为 null
     * @return 转换后的 VO;入参为 null 时返回 null
     */
    public static EventVo from(AgentSessionEvent event) {
        if (event == null) {
            return null;
        }
        JsonNode payload = null;
        if (event.getEventPayload() != null) {
            try {
                payload = OBJECT_MAPPER.readTree(event.getEventPayload());
            } catch (Exception ignored) {
                // 解析失败置 null,不阻塞其他字段
                log.warn("parse eventPayload failed,不影响主流程", ignored);
            }
        }
        return new EventVo(event.getEventType(), payload, event.getCreatedAt());
    }
}
