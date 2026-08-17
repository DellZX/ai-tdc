package com.aitdc.runtime.chat;

import java.util.List;

import org.springframework.ai.chat.messages.Message;

import com.aitdc.controller.chat.support.ToolCallbackEventWrapper;

/**
 * 运行前已装配好的聊天上下文。
 */
public record PreparedChatRuntime(
        ChatRuntimePreset preset,
        List<Message> messages,
        List<ToolCallbackEventWrapper> wrappedTools) {
}
