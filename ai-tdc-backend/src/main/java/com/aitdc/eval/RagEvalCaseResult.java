package com.aitdc.eval;

import java.util.List;

/**
 * RAG 检索评测单条结果。
 *
 * <p>记录召回命中的文件名轨迹以及 Recall@K / Precision@K / HitRate / MRR 等核心指标，
 * 便于报告输出与回归对比。</p>
 *
 * @param id                 用例 id
 * @param query              用户检索 query
 * @param retrievedFileNames 实际命中的文件名（按距离升序，越靠前越相关）
 * @param expectedFileNames  期望命中的文件名
 * @param recallAtK          召回率：|retrieved ∩ expected| / |expected|
 * @param precisionAtK       精确率：|retrieved ∩ expected| / |retrieved|
 * @param hitRate            命中率：只要命中 1 条即为 1，否则 0
 * @param mrr                平均倒数排名：1 / 首个相关结果的位置
 * @param latencyMs          检索耗时（毫秒）
 * @param errorMessage       检索失败时的错误信息，null 表示成功
 */
public record RagEvalCaseResult(
        String id,
        String query,
        List<String> retrievedFileNames,
        List<String> expectedFileNames,
        double recallAtK,
        double precisionAtK,
        double hitRate,
        double mrr,
        long latencyMs,
        String errorMessage) {
}
