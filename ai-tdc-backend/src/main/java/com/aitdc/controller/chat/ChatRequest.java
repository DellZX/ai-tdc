package com.aitdc.controller.chat;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record ChatRequest(
        @NotBlank(message = "message不能为空")
        @Size(max = 4000, message = "message长度不能超过4000")
        String message,
        @Size(max = 100, message = "conversationId长度不能超过100")
        String conversationId,
        List<@Positive Long> kbIds) {
}
