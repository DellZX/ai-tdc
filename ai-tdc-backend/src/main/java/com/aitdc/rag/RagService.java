package com.aitdc.rag;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import reactor.core.publisher.Flux;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * RAG 服务，封装文档上传、文本分割、向量嵌入、检索增强生成。
 *
 * <p>流程：
 * <ol>
 *   <li>上传文档 → 文本分割 → 嵌入 → 存入 PgVectorStore（PostgreSQL + pgvector）</li>
 *   <li>用户提问 → 嵌入查询 → 向量检索 Top-K → 拼接上下文 → ChatClient 生成回答</li>
 * </ol>
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Service
public class RagService {

    private static final int CHUNK_SIZE = 500;
    private static final int DEFAULT_TOP_K = 3;

    private final EmbeddingModel embeddingModel;
    private final PgVectorStore vectorStore;
    private final ChatClient chatClient;

    public RagService(EmbeddingModel embeddingModel,
                      PgVectorStore vectorStore,
                      ChatClient chatClient) {
        this.embeddingModel = embeddingModel;
        this.vectorStore = vectorStore;
        this.chatClient = chatClient;
    }

    /**
     * 上传文本文件，分割、嵌入后存入向量存储。
     *
     * @param file 上传的文件（txt/md 等）
     * @return 上传结果信息
     */
    public String uploadDocument(MultipartFile file) throws Exception {
        String content;
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            content = reader.lines().collect(Collectors.joining("\n"));
        }
        return uploadText(content, file.getOriginalFilename());
    }

    /**
     * 上传纯文本，分割、嵌入后存入向量存储。
     *
     * @param content  文本内容
     * @param filename 来源标识
     * @return 上传结果信息
     */
    public String uploadText(String content, String filename) {
        List<String> chunks = splitText(content);
        List<float[]> embeddings = embeddingModel.embed(chunks);

        List<TextDocument> documents = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            documents.add(TextDocument.of(
                chunks.get(i),
                Map.of("source", filename != null ? filename : "unknown", "chunk_index", String.valueOf(i))
            ).withEmbedding(embeddings.get(i)));
        }
        vectorStore.addAll(documents);

        return "已上传 " + chunks.size() + " 个文本块（来源：" + filename + "），向量库总计：" + vectorStore.size();
    }

    /**
     * 检索与查询最相关的文档片段。
     *
     * @param query 用户查询
     * @param topK  返回的文档数
     * @return 拼接后的上下文文本
     */
    public String retrieveContext(String query, int topK) {
        float[] queryEmbedding = embeddingModel.embed(query);
        List<TextDocument> results = vectorStore.search(queryEmbedding, topK);
        if (results.isEmpty()) {
            return "";
        }
        return results.stream()
            .map(TextDocument::content)
            .collect(Collectors.joining("\n\n---\n\n"));
    }

    /**
     * RAG 增强对话，流式返回。
     *
     * @param query 用户查询
     * @return SSE 流式响应
     */
    public Flux<String> ragChat(String query) {
        String context = retrieveContext(query, DEFAULT_TOP_K);
        String augmentedPrompt = context.isEmpty()
            ? query
            : "请基于以下参考文档回答问题。如果参考文档中没有相关信息，请说明并基于你的知识回答。\n\n"
                + "【参考文档】\n" + context + "\n\n【问题】" + query;
        return chatClient.prompt().user(augmentedPrompt).stream().content();
    }

    /**
     * 获取向量库状态。
     */
    public Map<String, Object> getStatus() {
        return Map.of(
            "document_count", vectorStore.size(),
            "embedding_dimensions", embeddingModel.dimensions()
        );
    }

    /**
     * 清空向量库。
     */
    public String clear() {
        long count = vectorStore.size();
        vectorStore.clear();
        return "已清空 " + count + " 条文档记录";
    }

    /**
     * 简单文本分割：按段落分割，超长段落按句子分割。
     */
    private List<String> splitText(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String[] paragraphs = text.split("\n\n");
        List<String> chunks = new ArrayList<>();
        for (String para : paragraphs) {
            String trimmed = para.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (trimmed.length() <= CHUNK_SIZE) {
                chunks.add(trimmed);
            } else {
                chunks.addAll(splitLongParagraph(trimmed));
            }
        }
        return chunks;
    }

    /**
     * 分割超长段落：按句号/问号/感叹号分割。
     */
    private List<String> splitLongParagraph(String paragraph) {
        String[] sentences = paragraph.split("(?<=[。.!?！？])\\s*");
        List<String> chunks = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String sentence : sentences) {
            if (current.length() + sentence.length() > CHUNK_SIZE && current.length() > 0) {
                chunks.add(current.toString().trim());
                current = new StringBuilder(sentence);
            } else {
                current.append(sentence);
            }
        }
        if (current.length() > 0) {
            chunks.add(current.toString().trim());
        }
        return chunks;
    }
}
