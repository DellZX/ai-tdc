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
 * @param model          模型名，可选；为空时用全局默认模型（OPENAI_MODEL 配置）。
 *                       用于前端"切换模型重试"：某模型调用失败时用户可换模型重新发送
 * @param thinking       深度思考模式，可选；true 时走 DeepSeek reasoner 模型
 *                       （MiniMax 无思考模式，思考请求统一路由到 deepseek-reasoner）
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
        String preset,
        @Pattern(regexp = "^$|^[A-Za-z0-9._\\-]{1,64}$",
                 message = "model 只能包含字母/数字/点/下划线/连字符，最长64")
        String model,
        Boolean thinking,
        @Size(max = 100, message = "skill长度不能超过100")
        @Pattern(regexp = "^$|^@?[A-Za-z0-9_\\-]{1,100}$",
                 message = "skill 只能以字母/数字/下划线/连字符组成，最长100")
        String skill) {

    /**
     * 兼容老调用方：不传 preset 时默认 null，由后端自动推断。
     */
    public ChatRequest(String message, String conversationId, List<Long> kbIds) {
        this(message, conversationId, kbIds, null, null, null, null);
    }
}
