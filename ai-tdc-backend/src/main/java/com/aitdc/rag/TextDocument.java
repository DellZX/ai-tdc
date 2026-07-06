package com.aitdc.rag;

import java.util.Map;

/**
 * 文档记录，用于 RAG 检索。
 *
 * @param content    文本内容
 * @param metadata   元数据（如文件名、来源等）
 * @param embedding  向量嵌入（与 content 对应）
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
public record TextDocument(
    String content,
    Map<String, String> metadata,
    float[] embedding
) {

    /**
     * 创建不含嵌入的文档（嵌入由 RagService 后续填充）。
     */
    public static TextDocument of(String content, Map<String, String> metadata) {
        return new TextDocument(content, metadata, null);
    }

    /**
     * 填充嵌入向量，返回新实例。
     */
    public TextDocument withEmbedding(float[] emb) {
        return new TextDocument(content, metadata, emb);
    }
}
