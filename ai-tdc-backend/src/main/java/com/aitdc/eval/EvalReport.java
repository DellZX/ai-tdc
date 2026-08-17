package com.aitdc.eval;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 评测汇总报告。
 */
public record EvalReport(
        String suiteName,
        LocalDateTime generatedAt,
        int totalCases,
        int passedCases,
        double averageCoverage,
        double averageLatencyMs,
        List<EvalCaseResult> results) {
}
