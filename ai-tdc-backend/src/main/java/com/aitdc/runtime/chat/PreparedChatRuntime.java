package com.aitdc.runtime.chat;

import java.util.List;

import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.tool.ToolCallback;

/**
 * 运行前已装配好的聊天上下文。
 *
 * <p>wrappedTools 元素两类：{@link ToolCallbackEventWrapper}（主 agent 工具，含调用记录）
 * 与 {@link SubagentDispatchTool}（子 agent 编排工具）。</p>
 */
public record PreparedChatRuntime(
        ChatRuntimePreset preset,
        List<Message> messages,
        List<ToolCallback> wrappedTools) {
}
