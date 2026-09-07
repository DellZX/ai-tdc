package com.aitdc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 工作区 SQL 查询请求 DTO。
 *
 * <p>注意：请求体不使用 {@code @JsonNaming(SnakeCaseStrategy)}。运行时 ObjectMapper
 * 忽略该注解（已实测），请求 DTO 按 Java 字段名(camelCase)绑定，前端 POST 体用 camelCase。</p>
 *
 * @param sql SQL 语句
 */
public record QueryRequest(
        @NotBlank(message = "SQL不能为空")
        @Size(max = 5000, message = "SQL长度不能超过5000")
        String sql) {
}
