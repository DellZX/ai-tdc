package com.aitdc.mcp.tool;

import java.util.HashMap;
import java.util.Map;

import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import com.aitdc.client.TdcApiClient;
import com.aitdc.model.BackendApi;
import com.aitdc.model.HttpMethod;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * 动态 API 工具回调。
 *
 * <p>将单个 {@link BackendApi} 包装为 Spring AI {@link ToolCallback}，
 * 使大模型能够通过 function calling 调用该后端接口。
 * 调用时通过 {@link TdcApiClient} 转发请求（含 auth header），
 * 返回 center-data 的 JSON 响应。</p>
 *
 * @author ai-tdc
 * @date 2026-07-15
 */
public class DynamicApiToolCallback implements ToolCallback {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final BackendApi api;
    private final HttpMethod httpMethod;
    private final TdcApiClient tdcApiClient;
    private final String toolName;
    private final String toolDescription;
    private final String inputSchema;

    /**
     * 构造动态工具回调。
     *
     * @param api         后端 API 定义
     * @param httpMethod  HTTP 方法
     * @param tdcApiClient TDC API 客户端（用于转发请求）
     */
    public DynamicApiToolCallback(BackendApi api, HttpMethod httpMethod, TdcApiClient tdcApiClient) {
        this.api = api;
        this.httpMethod = httpMethod;
        this.tdcApiClient = tdcApiClient;
        this.toolName = generateToolName(api.getPattern(), httpMethod);
        this.toolDescription = generateDescription(api);
        this.inputSchema = generateInputSchema(httpMethod);
    }

    @Override
    public ToolDefinition getToolDefinition() {
        return new ToolDefinition() {
            @Override
            public String name() {
                return toolName;
            }

            @Override
            public String description() {
                return toolDescription;
            }

            @Override
            public String inputSchema() {
                return inputSchema;
            }
        };
    }

    @Override
    public String call(String toolInput) {
        try {
            JsonNode inputNode = OBJECT_MAPPER.readTree(toolInput);
            JsonNode paramsNode = inputNode.path("params");

            Map<String, String> params = new HashMap<>();
            if (paramsNode.isObject()) {
                paramsNode.fields().forEachRemaining(entry ->
                    params.put(entry.getKey(), entry.getValue().asText()));
            }

            String result;
            if (httpMethod == HttpMethod.GET) {
                result = tdcApiClient.get(api.getPattern(), params);
            } else {
                Object body = params.isEmpty() ? Map.of() : params;
                result = tdcApiClient.post(api.getPattern(), body);
            }

            return result != null ? result : "{\"error\": \"无返回数据\"}";
        } catch (Exception e) {
            return "{\"error\": \"" + e.getMessage() + "\"}";
        }
    }

    /**
     * 从 API pattern + HTTP 方法生成工具名（包含方法以避免 GET/POST 同路径导致重名）。
     * GET  /backend/chart/query → tdc_get_backend_chart_query
     * POST /backend/chart/query → tdc_post_backend_chart_query
     */
    private String generateToolName(String pattern, HttpMethod method) {
        String cleaned = pattern.replaceAll("^/+", "").replaceAll("/+", "_");
        cleaned = cleaned.replaceAll("[^a-zA-Z0-9_]", "_");
        return "tdc_" + method.name().toLowerCase() + "_" + cleaned;
    }

    /**
     * 生成工具描述，包含接口路径和 HTTP 方法。
     */
    private String generateDescription(BackendApi api) {
        String desc = api.getDescription();
        if (desc == null || desc.isBlank()) {
            desc = "调用 TDC 接口";
        }
        return String.format("%s（%s %s）。通过此工具可以%s。传入参数请放在 params 对象中。",
            desc, httpMethod.name(), api.getPattern(), desc);
    }

    /**
     * 生成通用输入 Schema。
     * GET 请求参数作为 params 对象的属性，POST 请求同理。
     */
    private String generateInputSchema(HttpMethod httpMethod) {
        ObjectNode schema = OBJECT_MAPPER.createObjectNode();
        schema.put("type", "object");

        ObjectNode properties = OBJECT_MAPPER.createObjectNode();
        ObjectNode paramsProperty = OBJECT_MAPPER.createObjectNode();
        paramsProperty.put("type", "object");
        paramsProperty.put("description", "请求参数键值对");
        properties.set("params", paramsProperty);

        schema.set("properties", properties);
        return schema.toString();
    }

    /** 获取工具名 */
    public String getToolName() {
        return toolName;
    }

    /** 获取工具描述 */
    public String getToolDescription() {
        return toolDescription;
    }

    /** 获取关联的 API */
    public BackendApi getApi() {
        return api;
    }

    /** 获取 HTTP 方法 */
    public HttpMethod getHttpMethod() {
        return httpMethod;
    }
}
