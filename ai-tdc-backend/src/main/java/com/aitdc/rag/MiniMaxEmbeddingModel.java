package com.aitdc.rag;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.embedding.EmbeddingResponseMetadata;
import org.springframework.ai.embedding.Embedding;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * MiniMax Embedding 模型适配器。
 *
 * <p>MiniMax 的 embedding API 与 OpenAI 格式不兼容：
 * <ul>
 *   <li>请求字段是 {@code texts} 而非 {@code input}</li>
 *   <li>响应字段是 {@code vectors} 而非 {@code data}</li>
 *   <li>需要额外传 {@code type} 参数（db/query）</li>
 * </ul>
 * 因此不能直接用 Spring AI 的 OpenAiEmbeddingModel，需要自定义实现。
 * 使用 @Primary 覆盖 Spring AI 自动装配的 OpenAiEmbeddingModel Bean。
 *
 * @author ai-tdc
 * @date 2026-08-04
 */
@Component
@Primary
public class MiniMaxEmbeddingModel implements EmbeddingModel {

    private static final Logger log = LoggerFactory.getLogger(MiniMaxEmbeddingModel.class);

    /** MiniMax embo-01 模型输出 1536 维向量 */
    private static final int DIMENSIONS = 1536;

    private final RestClient restClient;
    private final String apiKey;
    private final String model;

    public MiniMaxEmbeddingModel(
            @Value("${spring.ai.openai.api-key}") String apiKey,
            @Value("${spring.ai.openai.base-url}") String baseUrl,
            @Value("${spring.ai.openai.embedding.options.model:embo-01}") String model) {
        this.apiKey = apiKey;
        this.model = model;
        // baseUrl 形如 https://api.minimaxi.com/v1，embedding 端点为 /embeddings
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .build();
    }

    @Override
    public float[] embed(String text) {
        List<float[]> results = embedBatch(List.of(text), "query");
        return results.get(0);
    }

    @Override
    public float[] embed(Document document) {
        return embed(document.getText());
    }

    @Override
    public List<float[]> embed(List<String> texts) {
        return embedBatch(texts, "db");
    }

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        List<float[]> vectors = embedBatch(request.getInstructions(), "db");
        List<Embedding> embeddings = new ArrayList<>();
        for (int i = 0; i < vectors.size(); i++) {
            embeddings.add(new Embedding(vectors.get(i), i));
        }
        return new EmbeddingResponse(embeddings, new EmbeddingResponseMetadata());
    }

    @Override
    public int dimensions() {
        return DIMENSIONS;
    }

    /**
     * 调用 MiniMax embedding API 批量嵌入文本。
     *
     * @param texts 待嵌入的文本列表
     * @param type  嵌入类型：db=入库时用，query=查询时用
     * @return 向量列表，与输入文本一一对应
     */
    @SuppressWarnings("unchecked")
    private List<float[]> embedBatch(List<String> texts, String type) {
        if (texts == null || texts.isEmpty()) {
            return List.of();
        }

        Map<String, Object> requestBody = Map.of(
                "model", model,
                "texts", texts,
                "type", type
        );

        try {
            Map<String, Object> response = restClient.post()
                    .uri("/embeddings")
                    .headers(h -> {
                        h.setContentType(MediaType.APPLICATION_JSON);
                        h.setBearerAuth(apiKey);
                    })
                    .body(requestBody)
                    .retrieve()
                    .body(Map.class);

            if (response == null || response.get("vectors") == null) {
                // MiniMax 错误响应: {"vectors":null,"base_resp":{"status_code":2013,...}}
                Object baseResp = response != null ? response.get("base_resp") : null;
                String errorMsg = "MiniMax embedding 返回空 vectors";
                if (baseResp instanceof Map<?, ?> br) {
                    errorMsg += ", status: " + br.get("status_code") + ", msg: " + br.get("status_msg");
                }
                throw new RuntimeException(errorMsg);
            }

            List<List<Number>> rawVectors = (List<List<Number>>) response.get("vectors");
            List<float[]> result = new ArrayList<>(rawVectors.size());
            for (List<Number> vec : rawVectors) {
                float[] arr = new float[vec.size()];
                for (int i = 0; i < vec.size(); i++) {
                    arr[i] = vec.get(i).floatValue();
                }
                result.add(arr);
            }
            log.debug("MiniMax embedding 成功: {} 条文本 -> {} 维向量", texts.size(), result.get(0).length);
            return result;
        } catch (RuntimeException e) {
            log.error("MiniMax embedding 调用失败: {}", e.getMessage());
            throw e;
        }
    }
}
