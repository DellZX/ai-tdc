package com.aitdc.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 自然语言 AI 查询请求 DTO。
 *
 * @param question 用户问题
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record AiQueryRequest(
        @NotBlank(message = "问题不能为空")
        @Size(max = 500, message = "问题长度不能超过500")
        String question) {
}
