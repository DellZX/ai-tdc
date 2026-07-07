package com.aitdc.rag;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Redis 向量存储，用于 RAG 检索。
 *
 * <p>使用 Redis Hash 存储文档内容和向量嵌入，通过 Redis Set 维护文档 ID 集合。
 * 检索时从 Redis 加载所有文档向量，在 Java 端进行余弦相似度计算并返回 Top-K。
 *
 * <p>Key 设计：
 * <ul>
 *   <li>文档 Hash: {@code ai_tdc:rag:doc:{id}} — fields: content, source, chunk_index, embedding</li>
 *   <li>文档 ID 集合: {@code ai_tdc:rag:doc_ids} — Set of document IDs</li>
 * </ul>
 *
 * @author ai-tdc
 * @date 2026-07-06
 */
@Component
public class RedisVectorStore {

    private static final String DOC_KEY_PREFIX = "ai_tdc:rag:doc:";
    private static final String DOC_IDS_KEY = "ai_tdc:rag:doc_ids";

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public RedisVectorStore(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = new ObjectMapper();
    }

    /**
     * 添加文档到向量存储。
     */
    public void add(TextDocument document) {
        if (document == null || document.embedding() == null) {
            return;
        }
        String id = UUID.randomUUID().toString();
        try {
            String embeddingJson = objectMapper.writeValueAsString(document.embedding());
            redisTemplate.opsForHash().put(DOC_KEY_PREFIX + id, "content", document.content());
            redisTemplate.opsForHash().put(DOC_KEY_PREFIX + id, "embedding", embeddingJson);
            if (document.metadata() != null) {
                redisTemplate.opsForHash().put(DOC_KEY_PREFIX + id, "source",
                    document.metadata().getOrDefault("source", "unknown"));
                redisTemplate.opsForHash().put(DOC_KEY_PREFIX + id, "chunk_index",
                    document.metadata().getOrDefault("chunk_index", "0"));
            }
            redisTemplate.opsForSet().add(DOC_IDS_KEY, id);
        } catch (JsonProcessingException e) {
            throw new RuntimeException("序列化向量嵌入失败", e);
        }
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
        Set<String> ids = redisTemplate.opsForSet().members(DOC_IDS_KEY);
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        List<Map.Entry<TextDocument, Float>> scored = new ArrayList<>();
        for (String id : ids) {
            Map<Object, Object> fields = redisTemplate.opsForHash().entries(DOC_KEY_PREFIX + id);
            if (fields.isEmpty()) {
                continue;
            }
            String content = (String) fields.get("content");
            String embeddingJson = (String) fields.get("embedding");
            String source = (String) fields.getOrDefault("source", "unknown");
            String chunkIndex = (String) fields.getOrDefault("chunk_index", "0");
            if (content == null || embeddingJson == null) {
                continue;
            }
            try {
                float[] docEmbedding = objectMapper.readValue(embeddingJson, float[].class);
                float similarity = cosineSimilarity(queryEmbedding, docEmbedding);
                TextDocument doc = TextDocument.of(
                    content,
                    Map.of("source", source, "chunk_index", chunkIndex, "id", id)
                ).withEmbedding(docEmbedding);
                scored.add(Map.entry(doc, similarity));
            } catch (JsonProcessingException e) {
                continue;
            }
        }
        scored.sort(Comparator.comparing(Map.Entry<TextDocument, Float>::getValue).reversed());
        return scored.stream().limit(topK).map(Map.Entry::getKey).toList();
    }

    /**
     * 获取当前存储的文档数量。
     */
    public long size() {
        Long size = redisTemplate.opsForSet().size(DOC_IDS_KEY);
        return size != null ? size : 0;
    }

    /**
     * 清空存储。
     */
    public void clear() {
        Set<String> ids = redisTemplate.opsForSet().members(DOC_IDS_KEY);
        if (ids != null) {
            for (String id : ids) {
                redisTemplate.delete(DOC_KEY_PREFIX + id);
            }
        }
        redisTemplate.delete(DOC_IDS_KEY);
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
