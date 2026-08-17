package com.aitdc.runtime.chat;

import java.util.List;

import org.springframework.security.core.Authentication;

import com.aitdc.model.ChatHistory;

/**
 * 一次聊天执行请求的运行时上下文。
 */
public record ChatExecutionRequest(
        String sessionId,
        String turnId,
        String message,
        List<ChatHistory> history,
        Integer userId,
        String userEmail,
        String token,
        Authentication authentication) {
}
