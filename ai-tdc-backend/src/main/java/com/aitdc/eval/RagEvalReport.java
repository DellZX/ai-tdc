package com.aitdc.eval;

import java.time.LocalDateTime;
import java.util.List;

/**
 * RAG 检索评测汇总报告。
 *
 * <p>聚合所有用例的 Recall@K / HitRate / MRR 指标，输出到 {@code evals/reports/rag-recall-<ts>.json}。</p>
 *
 * @param suiteName          用例集名称（如 rag-recall）
 * @param generatedAt        报告生成时间
 * @param totalCases         用例总数
 * @param averageRecallAtK   平均 Recall@K
 * @param averageHitRate     平均 HitRate
 * @param averageMrr         平均 MRR
 * @param averageLatencyMs   平均检索耗时（毫秒）
 * @param results            明细结果列表
 */
public record RagEvalReport(
        String suiteName,
        LocalDateTime generatedAt,
        int totalCases,
        double averageRecallAtK,
        double averageHitRate,
        double averageMrr,
        double averageLatencyMs,
        List<RagEvalCaseResult> results) {
}
