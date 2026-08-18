package com.aitdc.dto;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 聊天请求。
 *
 * @param message        用户消息
 * @param conversationId 会话 id，为空则后端生成新会话
 * @param kbIds          RAG 知识库 id 列表，非空时启用 RAG 上下文
 * @param preset         运行时预设名，可选；为空时由后端按 kbIds 自动推断
 *                       （有 kbIds 用 rag-debug，无 kbIds 用 chat-standard）
 *                       可选值：chat-standard / chat-restricted / rag-debug / eval-replay / workflow-analysis
 */
public record ChatRequest(
        @NotBlank(message = "message不能为空")
        @Size(max = 4000, message = "message长度不能超过4000")
        String message,
        @Size(max = 100, message = "conversationId长度不能超过100")
        String conversationId,
        List<@Positive Long> kbIds,
        @Pattern(regexp = "^$|^(chat-standard|chat-restricted|rag-debug|eval-replay|workflow-analysis)$",
                 message = "preset 只能是 chat-standard / chat-restricted / rag-debug / eval-replay / workflow-analysis")
        String preset) {

    /**
     * 兼容老调用方：不传 preset 时默认 null，由后端自动推断。
     */
    public ChatRequest(String message, String conversationId, List<Long> kbIds) {
        this(message, conversationId, kbIds, null);
    }
}
