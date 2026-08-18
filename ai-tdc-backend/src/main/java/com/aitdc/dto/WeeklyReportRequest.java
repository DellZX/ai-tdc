package com.aitdc.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import jakarta.validation.constraints.Size;

/**
 * 周报生成请求 DTO。
 *
 * @param topic 主题(可选)
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record WeeklyReportRequest(
        @Size(max = 100, message = "topic长度不能超过100")
        String topic) {
}
