package com.aitdc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * RAG 对话请求 DTO。
 *
 * <p>注意：请求体不使用 {@code @JsonNaming(SnakeCaseStrategy)}。运行时 ObjectMapper
 * 忽略该注解（已实测），请求 DTO 按 Java 字段名(camelCase)绑定，前端 POST 体用 camelCase。</p>
 *
 * @param query 用户查询
 */
public record RagChatRequest(
        @NotBlank(message = "query不能为空")
        @Size(max = 500, message = "query长度不能超过500")
        String query) {
}
