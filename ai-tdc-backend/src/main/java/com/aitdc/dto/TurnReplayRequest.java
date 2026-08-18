package com.aitdc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 按 turnId 重放某次 turn 的请求。
 *
 * @param turnId          要重放的原始 turn id（必填，从事件表查原始 input）
 * @param presetOverride  可选：覆盖原始 preset；为空则用原 turn 的 preset
 *                        可选值：chat-standard / chat-restricted / rag-debug / eval-replay
 */
public record TurnReplayRequest(
        @NotBlank @Size(max = 100) String turnId,
        @Pattern(regexp = "^$|^(chat-standard|chat-restricted|rag-debug|eval-replay|workflow-analysis)$")
        String presetOverride) {
}
