package com.aitdc.rag;

/**
 * RAG 检索命中的单个文本分块。
 */
public class RagRetrievalChunk {

    private final String content;
    private final String source;
    private final String fileName;
    private final int chunkIndex;
    private final Double distance;

    public RagRetrievalChunk(String content, String source, String fileName, int chunkIndex, Double distance) {
        this.content = content;
        this.source = source;
        this.fileName = fileName;
        this.chunkIndex = chunkIndex;
        this.distance = distance;
    }

    public String getContent() {
        return content;
    }

    public String getSource() {
        return source;
    }

    public String getFileName() {
        return fileName;
    }

    public int getChunkIndex() {
        return chunkIndex;
    }

    public Double getDistance() {
        return distance;
    }
}
