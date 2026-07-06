package com.aitdc.rag;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

/**
 * 内存向量存储，用于开发环境的 RAG 检索。
 *
 * <p>使用余弦相似度进行 Top-K 检索。生产环境应替换为 PgVector / Redis 等持久化方案。
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Component
public class InMemoryVectorStore {

    private final List<TextDocument> store = new ArrayList<>();

    /**
     * 添加文档到向量存储。
     */
    public synchronized void add(TextDocument document) {
        if (document != null && document.embedding() != null) {
            store.add(document);
        }
    }

    /**
     * 批量添加文档。
     */
    public synchronized void addAll(List<TextDocument> documents) {
        if (documents != null) {
            documents.stream()
                .filter(d -> d.embedding() != null)
                .forEach(store::add);
        }
    }

    /**
     * 基于查询向量进行 Top-K 余弦相似度检索。
     *
     * @param queryEmbedding 查询向量
     * @param topK           返回的最大文档数
     * @return 按相似度降序排列的文档列表
     */
    public synchronized List<TextDocument> search(float[] queryEmbedding, int topK) {
        if (store.isEmpty() || queryEmbedding == null) {
            return List.of();
        }
        return store.stream()
            .map(doc -> Map.entry(doc, cosineSimilarity(queryEmbedding, doc.embedding())))
            .sorted(Comparator.comparing(Map.Entry<TextDocument, Float>::getValue).reversed())
            .limit(topK)
            .map(Map.Entry::getKey)
            .toList();
    }

    /**
     * 获取当前存储的文档数量。
     */
    public synchronized int size() {
        return store.size();
    }

    /**
     * 清空存储。
     */
    public synchronized void clear() {
        store.clear();
    }

    /**
     * 计算两个向量的余弦相似度。
     */
    private static float cosineSimilarity(float[] a, float[] b) {
        if (a.length != b.length) {
            return 0f;
        }
        float dot = 0f;
        float normA = 0f;
        float normB = 0f;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            normA += a[i] * a[i];
            normB += b[i] * b[i];
        }
        float denom = (float) (Math.sqrt(normA) * Math.sqrt(normB));
        return denom == 0f ? 0f : dot / denom;
    }
}
