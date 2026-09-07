package com.aitdc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 工作流请求体。
 *
 * <p>注意：请求体使用 camelCase。运行时 ObjectMapper 忽略
 * {@code @JsonNaming(SnakeCaseStrategy)} 注解（已实测），请求 DTO 按 Java
 * 字段名(camelCase)绑定，前端 POST 体须使用 {@code workflowType}。</p>
 *
 * @param query        用户查询
 * @param workflowType 工作流类型:sequential(默认)或 supervisor
 */
public record WorkflowRequest(
        @NotBlank(message = "查询内容不能为空")
        @Size(max = 500, message = "查询内容不超过500字符")
        String query,

        @Size(max = 20, message = "工作流类型不超过20字符")
        String workflowType
) {}
