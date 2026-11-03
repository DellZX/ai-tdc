package com.aitdc.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 工具注册条目人工字段更新请求（JSON body）。
 *
 * <p>原实现用 {@code @RequestParam} 从 query string 取参，长文本（description/param_desc）
 * 拼 URL 会触发网关 414 Request-URI Too Large，故改为 JSON body 提交。
 * 前端提交 key 沿用 snake_case（param_desc），其余单词字段驼峰同形。</p>
 *
 * @author ai-tdc
 * @date 2026-11-03
 */
public record ToolRegistryUpdateRequest(
        /** 注册条目 id */
        @NotNull @Positive Integer id,
        /** 工具描述（缺省回填库中现值） */
        @Size(max = 2000) String description,
        /** 检索关键词，逗号分隔（缺省回填库中现值） */
        @Size(max = 500) String keywords,
        /** 参数说明 JSON 文本（缺省回填库中现值）；key 与前端提交对齐为 param_desc */
        @JsonProperty("param_desc") @Size(max = 8000) String paramDescJson,
        /** 目标状态 enabled/disabled（缺省保持现值） */
        @Size(max = 16) String status) {
}
