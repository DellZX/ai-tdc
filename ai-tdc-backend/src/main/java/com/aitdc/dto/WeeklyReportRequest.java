package com.aitdc.dto;

import jakarta.validation.constraints.Size;

/**
 * 周报生成请求 DTO。
 *
 * <p>注意：请求体不使用 {@code @JsonNaming(SnakeCaseStrategy)}。运行时 ObjectMapper
 * 忽略该注解（已实测），请求 DTO 按 Java 字段名(camelCase)绑定，前端 POST 体用 camelCase。</p>
 *
 * @param topic 主题(可选)
 */
public record WeeklyReportRequest(
        @Size(max = 100, message = "topic长度不能超过100")
        String topic) {
}
