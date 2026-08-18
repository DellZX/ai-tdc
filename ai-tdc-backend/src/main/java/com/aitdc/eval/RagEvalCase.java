package com.aitdc.eval;

import java.util.List;

/**
 * RAG 检索评测单条用例定义。
 *
 * <p>与端到端 {@link EvalCase} 不同，RAG 评测只考察检索层召回质量，
 * 不跑 LLM 生成，所以不携带 mockAnswer。判定指标基于检索命中的文件名集合。</p>
 *
 * @param id                       用例 id，唯一标识
 * @param query                    用户检索 query
 * @param kbIds                    限定知识库 id 列表，null/empty 表示不限制
 * @param topK                     召回条数，null 时由服务端按默认值（4）执行
 * @param expectedFileNames        期望命中的文件名列表，用于 Recall@K / HitRate / MRR 计算
 * @param expectedKeywordsInAnswer 期望答案中出现的关键词（可选，供后续 LLM 端到端评测复用）
 * @param category                 用例分类（rag / multi-kb / edge-case 等），用于报告分组统计
 */
public record RagEvalCase(
        String id,
        String query,
        List<Long> kbIds,
        Integer topK,
        List<String> expectedFileNames,
        List<String> expectedKeywordsInAnswer,
        String category) {

    /**
     * 兼容旧 5 字段构造器：topK / expectedKeywordsInAnswer / category 默认 null。
     */
    public RagEvalCase(String id, String query, List<Long> kbIds,
                       List<String> expectedFileNames, List<String> expectedKeywordsInAnswer) {
        this(id, query, kbIds, null, expectedFileNames, expectedKeywordsInAnswer, null);
    }
}
