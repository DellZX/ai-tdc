package com.aitdc.vo;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 工具信息记录。
 *
 * @param name        工具名称
 * @param description 工具描述
 * @param inputSchema 输入参数 Schema
 */
public record ToolInfo(
        String name,
        String description,
        @JsonProperty("input_schema") String inputSchema
) {}
