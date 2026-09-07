package com.aitdc.runtime.chat;

/**
 * 一次聊天执行的基础指标。
 *
 * <p>除耗时/工具数外，额外携带模型调用元信息（model / thinking / finish_reason / token 用量），
 * 供排查"幻觉、被截断、思考过长、上下文超限"等异常：finish_reason=length 说明回答被截断，
 * prompt/completion_tokens 可用于判断是否思考消耗过多预算。</p>
 */
public record ChatExecutionMetrics(
        String presetName,
        long latencyMs,
        int toolCallCount,
        /**
         * 实际使用的模型名（降级后可能是 deepseek-v4-flash）。可为 null（未记录到）。
         */
        String model,
        /**
         * 深度思考开关是否开启（对应 DeepSeek thinking=enabled）。可为 null（未知）。
         */
        Boolean thinkingEnabled,
        /**
         * 模型结束原因：stop / length / tool_calls / content_filter 等。可为 null（未知）。
         * length 表示回答因达到长度上限被截断——排查"只有思考没有结论"的关键信号。
         */
        String finishReason,
        /**
         * 本次调用 prompt token 用量。可为 null（未返回）。
         */
        Integer promptTokens,
        /**
         * 本次调用 completion token 用量。可为 null（未返回）。
         */
        Integer completionTokens,
        /**
         * 本次调用总 token 用量（prompt + completion）。可为 null（未返回）。
         */
        Integer totalTokens) {

    public ChatExecutionMetrics(String presetName, long latencyMs, int toolCallCount) {
        this(presetName, latencyMs, toolCallCount, null, null, null, null, null, null);
    }
}