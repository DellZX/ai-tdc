package com.aitdc.runtime.chat;

import java.util.List;

import com.aitdc.model.ToolCallRecord;

/**
 * 阻塞式聊天执行结果，供评测和离线任务复用。
 */
public record ChatBlockingExecutionResult(
        String content,
        List<ToolCallRecord> toolCalls,
        ChatExecutionMetrics metrics) {
}
