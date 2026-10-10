package com.aitdc.service.mcp;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.aitdc.client.TdcApiClient;
import com.aitdc.dto.ApiEndpointMetadata;
import com.aitdc.model.HttpMethod;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * center-data 接口元数据服务：拉取 /backend/api-metadata/list（反射全量端点）并做本地缓存。
 *
 * <p>缓存策略：进程内 volatile 快照 + 10 分钟 TTL，命中期间不发起网络请求；
 * 拉取失败（未登录/网络异常）返回空列表并降级，DynamicApiToolCallback 据此回退开放 params schema。</p>
 *
 * <p>鉴权说明：元数据接口在 center-data 已加白名单，走 {@link TdcApiClient#getInternal}
 * 的 X-Internal-Token 内部头（后台线程/定时任务无用户上下文也可用）。</p>
 *
 * @author ai-tdc
 * @date 2026-09-24
 */
@Service
public class ApiMetadataService {

    private static final Logger logger = LoggerFactory.getLogger(ApiMetadataService.class);

    /** 缓存 TTL：10 分钟 */
    private static final long CACHE_TTL_MS = 10 * 60 * 1000L;

    /** center-data 元数据接口路径（TdcApiClient baseUrl 已含 /center-data context-path） */
    private static final String METADATA_PATH = "/backend/api-metadata/list";

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final TdcApiClient tdcApiClient;

    /** 缓存快照（空列表表示尚未加载或拉取失败） */
    private volatile List<ApiEndpointMetadata> cache = List.of();

    /** 上次成功/尝试加载时间戳 */
    private volatile long cacheLoadedAt = 0L;

    public ApiMetadataService(TdcApiClient tdcApiClient) {
        this.tdcApiClient = tdcApiClient;
    }

    /**
     * 获取全量端点元数据（带 TTL 缓存）。
     */
    public List<ApiEndpointMetadata> listEndpoints() {
        if (System.currentTimeMillis() - cacheLoadedAt < CACHE_TTL_MS) {
            return cache;
        }
        synchronized (this) {
            if (System.currentTimeMillis() - cacheLoadedAt < CACHE_TTL_MS) {
                return cache;
            }
            cache = fetchEndpoints();
            cacheLoadedAt = System.currentTimeMillis();
            return cache;
        }
    }

    /**
     * 按 pattern + HTTP 方法查找端点元数据；找不到返回 null（调用方降级为开放 schema）。
     *
     * <p>pattern 双方均含 /center-data 前缀（backend_api 与元数据接口口径一致）；
     * 方法匹配规则：元数据为 ANY 时通配，多方法逗号串按包含关系匹配。</p>
     */
    public ApiEndpointMetadata findEndpoint(String pattern, HttpMethod httpMethod) {
        for (ApiEndpointMetadata endpoint : listEndpoints()) {
            if (!pattern.equals(endpoint.pattern())) {
                continue;
            }
            String metadataMethod = endpoint.httpMethod();
            if (metadataMethod == null || "ANY".equals(metadataMethod)
                    || (httpMethod != null && metadataMethod.contains(httpMethod.name()))) {
                return endpoint;
            }
        }
        return null;
    }

    /**
     * 拉取并解析元数据接口；任何异常返回空列表（降级，不阻塞工具构建）。
     */
    private List<ApiEndpointMetadata> fetchEndpoints() {
        try {
            String body = tdcApiClient.getInternal(METADATA_PATH);
            JsonNode data = OBJECT_MAPPER.readTree(body).path("data");
            if (!data.isArray()) {
                return List.of();
            }
            List<ApiEndpointMetadata> result = new ArrayList<>(data.size());
            for (JsonNode node : data) {
                result.add(OBJECT_MAPPER.treeToValue(node, ApiEndpointMetadata.class));
            }
            logger.info("接口元数据加载成功: {} endpoints", result.size());
            return result;
        } catch (Exception e) {
            // 失败降级：返回空列表，DynamicApiToolCallback 回退开放 params schema
            logger.warn("接口元数据拉取失败，降级为开放 params schema: {}", e.getMessage());
            return List.of();
        }
    }
}
