package com.aitdc.eval;

import java.util.List;

/**
 * 单条评测用例定义。
 */
public record EvalCase(
        String id,
        String message,
        List<Long> kbIds,
        List<String> expectedKeywords,
        String mockAnswer) {
}
