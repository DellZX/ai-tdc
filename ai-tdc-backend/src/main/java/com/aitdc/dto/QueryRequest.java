package com.aitdc.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 工作区 SQL 查询请求 DTO。
 *
 * @param sql SQL 语句
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record QueryRequest(
        @NotBlank(message = "SQL不能为空")
        @Size(max = 5000, message = "SQL长度不能超过5000")
        String sql) {
}
