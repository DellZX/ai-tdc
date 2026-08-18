package com.aitdc.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * RAG 对话请求 DTO。
 *
 * @param query 用户查询
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record RagChatRequest(
        @NotBlank(message = "query不能为空")
        @Size(max = 500, message = "query长度不能超过500")
        String query) {
}
