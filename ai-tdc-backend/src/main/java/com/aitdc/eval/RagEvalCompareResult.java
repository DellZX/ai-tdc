package com.aitdc.eval;

import java.util.List;

/**
 * RAG 检索评测报告对比结果。
 *
 * <p>对比维度与端到端 {@link EvalCompareResult} 不同：
 * RAG 评测没有 passed/failed 概念，只有 Recall@K / HitRate / MRR 三个连续指标。
 * 回归判定基于"指标下降幅度"：Recall@K 下降 ≥ 0.1 视为回归，上升 ≥ 0.1 视为改进。</p>
 *
 * @param baselineSuiteName   基线 suite 名称
 * @param currentSuiteName    当前 suite 名称
 * @param deltaRecallAtK      平均 Recall@K 差值（current - baseline，正值=改进，负值=回归）
 * @param deltaHitRate        平均 HitRate 差值
 * @param deltaMrr            平均 MRR 差值
 * @param deltaLatencyMs      平均检索耗时差值（正值=变慢）
 * @param regressions         回归用例 id 列表（Recall@K 下降 ≥ 0.1）
 * @param improvements        改进用例 id 列表（Recall@K 上升 ≥ 0.1）
 * @param addedCases          新增用例 id 列表
 * @param removedCases        移除用例 id 列表
 * @param caseDiffs           每条用例的对比明细
 */
public record RagEvalCompareResult(
        String baselineSuiteName,
        String currentSuiteName,
        double deltaRecallAtK,
        double deltaHitRate,
        double deltaMrr,
        double deltaLatencyMs,
        List<String> regressions,
        List<String> improvements,
        List<String> addedCases,
        List<String> removedCases,
        List<CaseDiff> caseDiffs) {

    /**
     * 单条 RAG 用例的对比明细。
     *
     * @param id              用例 id
     * @param baselineRecall  基线 Recall@K（-1 表示基线没有此用例）
     * @param currentRecall   当前 Recall@K（-1 表示当前没有此用例）
     * @param deltaRecall     Recall@K 差值
     * @param baselineHitRate 基线 HitRate
     * @param currentHitRate  当前 HitRate
     * @param baselineMrr     基线 MRR
     * @param currentMrr      当前 MRR
     * @param status          状态：regression / improvement / unchanged / added / removed
     */
    public record CaseDiff(
            String id,
            double baselineRecall,
            double currentRecall,
            double deltaRecall,
            double baselineHitRate,
            double currentHitRate,
            double baselineMrr,
            double currentMrr,
            String status) {
    }
}
