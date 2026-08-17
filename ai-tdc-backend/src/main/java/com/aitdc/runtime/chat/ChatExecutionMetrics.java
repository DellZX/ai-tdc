package com.aitdc.runtime.chat;

/**
 * 一次聊天执行的基础指标。
 */
public record ChatExecutionMetrics(
        String presetName,
        long latencyMs,
        int toolCallCount) {
}
