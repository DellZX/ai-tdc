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
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * 阿里云百炼 Embedding 模型适配器（OpenAI 兼容格式）。
 *
 * <p>请求体 {@code {model, input, dimensions}}，响应 {@code data[i].embedding}，
 * 为 OpenAI 标准格式。使用 @Primary 覆盖 Spring AI 自动装配的 OpenAiEmbeddingModel Bean。
 * 维度默认 1536，与 pgvector {@code vector(1536)} 列对齐。</p>
 *
 * <p>百炼高峰期限流（429）常见：对限流与瞬时错误做指数退避重试。</p>
 *
 * @author ai-tdc
 * @date 2026-09-15
 */
@Component
@Primary
public class BailianEmbeddingModel implements EmbeddingModel {

    private static final Logger log = LoggerFactory.getLogger(BailianEmbeddingModel.class);

    /** 限流/瞬时错误重试次数（不含首次） */
    private static final int MAX_RETRIES = 3;

    /** 百炼单次请求的 input 条数上限（text-embedding-v4 实测限制 10，超限报 InvalidParameter） */
    private static final int API_MAX_BATCH_SIZE = 10;

    /** 重试退避基数（毫秒），按 2^n 指数增长：2s/4s/8s */
    private static final long RETRY_BACKOFF_BASE_MS = 2000;

    private final RestClient restClient;
    private final String apiKey;
    private final String model;
    private final int dimensions;

    public BailianEmbeddingModel(
            @Value("${spring.ai.openai.api-key}") String apiKey,
            @Value("${spring.ai.openai.base-url}") String baseUrl,
            @Value("${spring.ai.openai.embedding.options.model:text-embedding-v4}") String model,
            @Value("${spring.ai.openai.embedding.dimensions:1536}") int dimensions) {
        this.apiKey = apiKey;
        this.model = model;
        this.dimensions = dimensions;
        // baseUrl 形如 https://dashscope.aliyuncs.com/compatible-mode/v1，embedding 端点为 /embeddings
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .build();
    }

    @Override
    public float[] embed(String text) {
        return embedBatch(List.of(text)).get(0);
    }

    @Override
    public float[] embed(Document document) {
        return embed(document.getText());
    }

    @Override
    public List<float[]> embed(List<String> texts) {
        if (texts == null || texts.isEmpty()) {
            return List.of();
        }
        // 百炼单请求 input 上限 10 条,按上限拆子批依次调用后按序拼回
        List<float[]> all = new ArrayList<>(texts.size());
        for (int start = 0; start < texts.size(); start += API_MAX_BATCH_SIZE) {
            List<String> subBatch = texts.subList(start, Math.min(start + API_MAX_BATCH_SIZE, texts.size()));
            all.addAll(embedBatch(subBatch));
        }
        return all;
    }

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        // 统一走 embed() 的子批拆分,避免内部调用方一次传入超限条数
        List<float[]> vectors = embed(request.getInstructions());
        List<Embedding> embeddings = new ArrayList<>();
        for (int i = 0; i < vectors.size(); i++) {
            embeddings.add(new Embedding(vectors.get(i), i));
        }
        return new EmbeddingResponse(embeddings, new EmbeddingResponseMetadata());
    }

    @Override
    public int dimensions() {
        return dimensions;
    }

    /**
     * 调用百炼 embedding API 批量嵌入文本（OpenAI 格式），限流/瞬时错误自动重试。
     *
     * @param texts 待嵌入的文本列表
     * @return 向量列表，与输入文本一一对应
     */
    @SuppressWarnings("unchecked")
    private List<float[]> embedBatch(List<String> texts) {
        if (texts == null || texts.isEmpty()) {
            return List.of();
        }

        Map<String, Object> requestBody = Map.of(
                "model", model,
                "input", texts,
                "dimensions", dimensions
        );

        RestClientResponseException lastHttpError = null;
        for (int attempt = 0; attempt <= MAX_RETRIES; attempt++) {
            try {
                return doEmbed(texts, requestBody);
            } catch (RestClientResponseException e) {
                // 仅限流(429)与服务端错误(5xx)重试;参数/鉴权等 4xx 错误重试无意义
                int status = e.getStatusCode().value();
                if (status != 429 && status < 500) {
                    log.error("百炼 embedding 调用失败(不重试): status={}, body={}", status, e.getResponseBodyAsString());
                    throw e;
                }
                lastHttpError = e;
                waitBeforeRetry(attempt, status);
            } catch (ResourceAccessException e) {
                // 网络抖动等瞬时 IO 异常同样重试
                if (attempt == MAX_RETRIES) {
                    log.error("百炼 embedding 网络异常,重试耗尽: {}", e.getMessage());
                    throw e;
                }
                waitBeforeRetry(attempt, 0);
            }
        }
        log.error("百炼 embedding 限流重试耗尽: {}", lastHttpError.getMessage());
        throw lastHttpError;
    }

    /** 单次 embedding 调用与响应解析。 */
    @SuppressWarnings("unchecked")
    private List<float[]> doEmbed(List<String> texts, Map<String, Object> requestBody) {
        Map<String, Object> response = restClient.post()
                .uri("/embeddings")
                .headers(h -> {
                    h.setContentType(MediaType.APPLICATION_JSON);
                    h.setBearerAuth(apiKey);
                })
                .body(requestBody)
                .retrieve()
                .body(Map.class);

        // OpenAI 标准响应: {"data":[{"embedding":[...]},...], "usage":{...}}
        if (response == null || response.get("data") == null) {
            throw new RuntimeException("百炼 embedding 返回空 data: " + response);
        }

        List<Map<String, Object>> data = (List<Map<String, Object>>) response.get("data");
        List<float[]> result = new ArrayList<>(data.size());
        for (Map<String, Object> item : data) {
            List<Number> rawVector = (List<Number>) item.get("embedding");
            float[] arr = new float[rawVector.size()];
            for (int i = 0; i < rawVector.size(); i++) {
                arr[i] = rawVector.get(i).floatValue();
            }
            result.add(arr);
        }
        log.debug("百炼 embedding 成功: {} 条文本 -> {} 维向量", texts.size(), result.get(0).length);
        return result;
    }

    /** 重试前退避等待，并记录 warn 日志。status=0 表示网络异常场景。 */
    private void waitBeforeRetry(int attempt, int status) {
        long backoffMs = RETRY_BACKOFF_BASE_MS * (1L << attempt);
        log.warn("百炼 embedding 调用失败(status={}), {}ms 后第 {} 次重试", status, backoffMs, attempt + 1);
        try {
            Thread.sleep(backoffMs);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("重试等待被中断", ie);
        }
    }
}
