package com.aitdc.service.chat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import com.aitdc.vo.ChatModelVo;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/**
 * 模型目录服务：动态拉取各厂商（DeepSeek / MiniMax）的可用模型列表。
 *
 * <p>两家厂商均提供 OpenAI 兼容的 {@code GET {base-url}/models} 接口，
 * 厂商新增/下线模型时无需改代码，前端下拉自动跟随。
 * 结果内存缓存 10 分钟，避免每次打开对话页都请求厂商接口；
 * 全部厂商拉取失败时回退到内置默认列表，保证下拉始终可用（平滑过渡）。</p>
 *
 * @author ai-tdc
 * @date 2026-09-10
 */
@Service
public class ModelCatalogService {

    private static final Logger log = LoggerFactory.getLogger(ModelCatalogService.class);

    /** 缓存有效期：10 分钟 */
    private static final long CACHE_TTL_MS = 10 * 60 * 1000L;

    /** 厂商接口调用超时：模型列表是轻量接口，短超时即可 */
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(10);

    /** 内置兜底列表：全部厂商拉取失败时使用（与 2026-09 前端写死列表一致） */
    private static final List<ChatModelVo> DEFAULT_MODELS = List.of(
            ChatModelVo.of("deepseek-v4-flash", "DeepSeek-v4-flash", "DeepSeek"),
            ChatModelVo.of("deepseek-v4-pro", "DeepSeek-v4-pro", "DeepSeek"),
            ChatModelVo.of("MiniMax-M3", "MiniMax-M3", "MiniMax"),
            ChatModelVo.of("MiniMax-M2.7", "MiniMax-M2.7", "MiniMax"),
            ChatModelVo.of("MiniMax-M2.7-highspeed", "MiniMax-M2.7-highspeed", "MiniMax"));

    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    @Value("${spring.ai.openai.base-url}")
    private String miniMaxBaseUrl;

    @Value("${spring.ai.openai.api-key}")
    private String miniMaxApiKey;

    @Value("${deepseek.base-url}")
    private String deepSeekBaseUrl;

    @Value("${deepseek.api-key}")
    private String deepSeekApiKey;

    private volatile List<ChatModelVo> cachedModels;
    private volatile long cachedAt;

    public ModelCatalogService() {
        // 与项目内其他类保持一致：直接自建 ObjectMapper（Spring Boot 4 默认 Jackson 3，无 Jackson 2 bean）
        this.objectMapper = new ObjectMapper();

        // 独立 HTTP 工厂：仅用于厂商 /models 轻量查询，短超时快速失败
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                java.net.http.HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
        factory.setReadTimeout(READ_TIMEOUT);
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    /**
     * 查询可选模型列表（DeepSeek 在前为默认厂商，MiniMax 在后）。
     *
     * <p>优先返回缓存；缓存过期后重新拉取各厂商 /models 并合并。
     * 全部厂商失败时回退内置默认列表。</p>
     */
    public List<ChatModelVo> listModels() {
        List<ChatModelVo> cached = cachedModels;
        if (cached != null && System.currentTimeMillis() - cachedAt < CACHE_TTL_MS) {
            return cached;
        }

        List<ChatModelVo> merged = new ArrayList<>();
        merged.addAll(fetchProviderModels("DeepSeek", deepSeekBaseUrl, deepSeekApiKey));
        merged.addAll(fetchProviderModels("MiniMax", miniMaxBaseUrl, miniMaxApiKey));

        if (merged.isEmpty()) {

            // 全部厂商失败：回退内置默认列表，不写缓存（下次请求重试拉取）
            log.warn("All provider model catalogs failed, falling back to built-in default models");
            return List.copyOf(DEFAULT_MODELS);
        }

        cachedModels = List.copyOf(merged);
        cachedAt = System.currentTimeMillis();
        return cachedModels;
    }

    /**
     * 拉取单个厂商的模型列表（OpenAI 兼容 GET {base-url}/models）。
     * 失败只记 warn 返回空列表，不影响另一厂商。
     */
    private List<ChatModelVo> fetchProviderModels(String provider, String baseUrl, String apiKey) {
        try {
            String body = restClient.get()
                    .uri(stripTrailingSlash(baseUrl) + "/models")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                    .retrieve()
                    .body(String.class);

            JsonNode data = objectMapper.readTree(body).path("data");
            List<ChatModelVo> models = new ArrayList<>();
            if (data.isArray()) {
                for (JsonNode item : data) {
                    String id = item.path("id").asText("");
                    if (!id.isBlank()) {
                        models.add(ChatModelVo.of(id, prettifyLabel(id), provider));
                    }
                }
            }
            return models;
        } catch (Exception e) {
            log.warn("Failed to fetch model catalog from {}: {}", provider, e.getMessage());
            return List.of();
        }
    }

    /**
     * 展示名美化：仅把厂商前缀规范大小写（deepseek → DeepSeek），后缀保持官方原样，
     * 不硬编码任何具体模型名，厂商升级自动跟随。
     */
    private static String prettifyLabel(String modelId) {
        String lower = modelId.toLowerCase();
        if (lower.startsWith("deepseek")) {
            return "DeepSeek" + modelId.substring("deepseek".length());
        }
        if (lower.startsWith("minimax")) {
            return "MiniMax" + modelId.substring("minimax".length());
        }
        return modelId;
    }

    /** 去掉 base-url 末尾斜杠，避免拼出 //models */
    private static String stripTrailingSlash(String baseUrl) {
        return baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }
}
