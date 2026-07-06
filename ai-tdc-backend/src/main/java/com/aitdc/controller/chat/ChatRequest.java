package com.aitdc.controller.chat;

/**
 * Chat request DTO.
 *
 * @param message user message
 * @param conversationId optional conversation ID for context continuity
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
public record ChatRequest(String message, String conversationId) {
}
