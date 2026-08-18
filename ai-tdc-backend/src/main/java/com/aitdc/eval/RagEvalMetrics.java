package com.aitdc.eval;

import java.util.List;

/**
 * RAG 检索质量指标计算工具类（纯静态，无 Spring 依赖）。
 *
 * <p>核心指标定义：</p>
 * <ul>
 *   <li><b>Recall@K</b>：召回率 = |retrieved ∩ expected| / |expected|，衡量期望命中的文件被召回了多少</li>
 *   <li><b>Precision@K</b>：精确率 = |retrieved ∩ expected| / |retrieved|，衡量召回结果中有多少是相关的</li>
 *   <li><b>HitRate</b>：命中率 = 命中至少 1 条即为 1，否则 0，反映"是否召回到"</li>
 *   <li><b>MRR</b>：平均倒数排名 = 1 / 首个相关结果在 retrieved 中的位置，反映"相关结果排第几"</li>
 * </ul>
 *
 * <p>判定相关性的方式：retrieved 文件名与 expected 文件名完全匹配（区分大小写）。
 * 实际场景下若需要模糊匹配，可扩展为 startsWith / contains，但当前以精确匹配为基线。</p>
 */
public final class RagEvalMetrics {

    private RagEvalMetrics() {
    }

    /**
     * 计算 Recall@K。
     *
     * @param retrieved 实际召回的文件名列表（按距离升序）
     * @param expected  期望命中的文件名列表
     * @return 召回率，[0, 1]；expected 为空时返回 1（无期望即视为全部召回）
     */
    public static double recallAtK(List<String> retrieved, List<String> expected) {
        if (expected == null || expected.isEmpty()) {
            return 1D;
        }
        if (retrieved == null || retrieved.isEmpty()) {
            return 0D;
        }
        long hitCount = expected.stream().filter(retrieved::contains).count();
        return (double) hitCount / expected.size();
    }

    /**
     * 计算 Precision@K。
     *
     * @param retrieved 实际召回的文件名列表
     * @param expected  期望命中的文件名列表
     * @return 精确率，[0, 1]；retrieved 为空时返回 0
     */
    public static double precisionAtK(List<String> retrieved, List<String> expected) {
        if (retrieved == null || retrieved.isEmpty()) {
            return 0D;
        }
        if (expected == null || expected.isEmpty()) {
            return 1D;
        }
        long hitCount = expected.stream().filter(retrieved::contains).count();
        return (double) hitCount / retrieved.size();
    }

    /**
     * 计算 HitRate。
     *
     * @param retrieved 实际召回的文件名列表
     * @param expected  期望命中的文件名列表
     * @return 1.0 表示命中至少 1 条，0.0 表示未命中；expected 为空时返回 1
     */
    public static double hitRate(List<String> retrieved, List<String> expected) {
        if (expected == null || expected.isEmpty()) {
            return 1D;
        }
        if (retrieved == null || retrieved.isEmpty()) {
            return 0D;
        }
        return expected.stream().anyMatch(retrieved::contains) ? 1D : 0D;
    }

    /**
     * 计算 MRR（Mean Reciprocal Rank）。
     *
     * @param retrieved 实际召回的文件名列表（按相关度降序）
     * @param expected  期望命中的文件名列表
     * @return 1 / 首个相关结果的位置；未命中返回 0；expected 为空返回 1
     */
    public static double mrr(List<String> retrieved, List<String> expected) {
        if (expected == null || expected.isEmpty()) {
            return 1D;
        }
        if (retrieved == null || retrieved.isEmpty()) {
            return 0D;
        }
        for (int i = 0; i < retrieved.size(); i++) {
            if (expected.contains(retrieved.get(i))) {
                return 1D / (i + 1);
            }
        }
        return 0D;
    }
}
