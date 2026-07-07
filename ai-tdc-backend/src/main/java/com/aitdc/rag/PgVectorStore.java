package com.aitdc.rag;

import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * PostgreSQL + pgvector 向量存储，用于 RAG 检索。
 *
 * <p>使用 pgvector 扩展的 {@code vector(1536)} 类型存储文档嵌入向量，
 * 通过 HNSW 索引加速余弦相似度检索（{@code <=>} 操作符）。
 *
 * <p>表结构见 {@code ai-tdc-postgres.sql} 中的 {@code ai_td_rag_document} 表。
 *
 * @author ai-tdc
 * @date 2026-07-07
 */
@Component
public class PgVectorStore {

    private final JdbcTemplate jdbcTemplate;

    public PgVectorStore(@Qualifier("aiTdcDataSource") DataSource dataSource) {
        this.jdbcTemplate = new JdbcTemplate(dataSource);
    }

    /**
     * 添加文档到向量存储。
     *
     * @param document 文本文档（含嵌入向量）
     */
    public void add(TextDocument document) {
        if (document == null || document.embedding() == null) {
            return;
        }
        String source = document.metadata() != null
            ? document.metadata().getOrDefault("source", "unknown") : "unknown";
        String chunkIndexStr = document.metadata() != null
            ? document.metadata().getOrDefault("chunk_index", "0") : "0";
        int chunkIndex = Integer.parseInt(chunkIndexStr);
        String embeddingStr = toPgVector(document.embedding());

        jdbcTemplate.update(
            "INSERT INTO ai_td_rag_document (content, source, chunk_index, embedding) "
                + "VALUES (?, ?, ?, ?::vector)",
            document.content(), source, chunkIndex, embeddingStr
        );
    }

    /**
     * 批量添加文档。
     */
    public void addAll(List<TextDocument> documents) {
        if (documents != null) {
            documents.forEach(this::add);
        }
    }

    /**
     * 基于查询向量进行 Top-K 余弦相似度检索。
     *
     * @param queryEmbedding 查询向量
     * @param topK           返回的最大文档数
     * @return 按相似度降序排列的文档列表
     */
    public List<TextDocument> search(float[] queryEmbedding, int topK) {
        if (queryEmbedding == null) {
            return List.of();
        }
        String queryStr = toPgVector(queryEmbedding);
        return jdbcTemplate.query(
            "SELECT content, source, chunk_index FROM ai_td_rag_document "
                + "ORDER BY embedding <=> ?::vector LIMIT ?",
            (rs, rowNum) -> {
                String content = rs.getString("content");
                String source = rs.getString("source");
                int chunkIndex = rs.getInt("chunk_index");
                return TextDocument.of(content,
                    Map.of("source", source, "chunk_index", String.valueOf(chunkIndex)));
            },
            queryStr, topK
        );
    }

    /**
     * 获取当前存储的文档数量。
     */
    public long size() {
        Long count = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM ai_td_rag_document", Long.class);
        return count != null ? count : 0;
    }

    /**
     * 清空存储。
     */
    public void clear() {
        jdbcTemplate.update("DELETE FROM ai_td_rag_document");
    }

    /**
     * 将 float[] 转换为 pgvector 字符串格式：[v1,v2,...,vN]
     */
    private static String toPgVector(float[] embedding) {
        StringBuilder sb = new StringBuilder(embedding.length * 12);
        sb.append('[');
        for (int i = 0; i < embedding.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(embedding[i]);
        }
        sb.append(']');
        return sb.toString();
    }
}
