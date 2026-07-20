package com.aitdc.controller.chat;

import java.util.List;

public record ChatRequest(String message, String conversationId, List<Long> kbIds) {
}
