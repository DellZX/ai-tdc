package com.aitdc.controller.agent;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Agent 元信息，用于 GET /agents 接口返回可用 Agent 列表。
 *
 * @param name Agent 标识名
 * @param displayName Agent 展示名称
 * @param description Agent 描述
 * @param endpoint Agent 调用端点
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
public record AgentInfo(
    String name,
    @JsonProperty("display_name") String displayName,
    String description,
    String endpoint
) {
}
