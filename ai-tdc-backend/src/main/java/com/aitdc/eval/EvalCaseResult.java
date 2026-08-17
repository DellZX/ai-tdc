package com.aitdc.eval;

import java.util.List;

import com.aitdc.runtime.chat.ChatExecutionMetrics;

/**
 * 单条评测结果。
 */
public record EvalCaseResult(
        String id,
        boolean passed,
        double keywordCoverage,
        List<String> missingKeywords,
        String answer,
        String responseSource,
        String errorMessage,
        ChatExecutionMetrics metrics) {
}
