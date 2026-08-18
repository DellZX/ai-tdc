package com.aitdc.runtime.chat;

import java.util.List;

import org.springframework.ai.chat.messages.Message;

/**
 * 运行前已装配好的聊天上下文。
 */
public record PreparedChatRuntime(
        ChatRuntimePreset preset,
        List<Message> messages,
        List<ToolCallbackEventWrapper> wrappedTools) {
}
