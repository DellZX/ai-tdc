package com.aitdc.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 工作流请求体。
 *
 * @param query        用户查询
 * @param workflowType 工作流类型:sequential(默认)或 supervisor
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record WorkflowRequest(
        @NotBlank(message = "查询内容不能为空")
        @Size(max = 500, message = "查询内容不超过500字符")
        String query,

        @Size(max = 20, message = "工作流类型不超过20字符")
        String workflowType
) {}
