package com.aitdc.rag;

import java.util.List;

/**
 * RAG 检索结果，包含上下文拼装结果与命中轨迹。
 */
public class RagRetrievalResult {

    private final String context;
    private final List<RagRetrievalChunk> chunks;
    private final String errorMessage;

    public RagRetrievalResult(String context, List<RagRetrievalChunk> chunks, String errorMessage) {
        this.context = context;
        this.chunks = chunks == null ? List.of() : List.copyOf(chunks);
        this.errorMessage = errorMessage;
    }

    public static RagRetrievalResult empty() {
        return new RagRetrievalResult("", List.of(), null);
    }

    public static RagRetrievalResult error(String errorMessage) {
        return new RagRetrievalResult("", List.of(), errorMessage);
    }

    public String getContext() {
        return context;
    }

    public List<RagRetrievalChunk> getChunks() {
        return chunks;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public boolean hasContext() {
        return context != null && !context.isBlank();
    }
}
