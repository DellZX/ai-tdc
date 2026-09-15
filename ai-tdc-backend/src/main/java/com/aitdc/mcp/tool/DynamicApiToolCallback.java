package com.aitdc.mcp.tool;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import com.aitdc.client.TdcApiClient;
import com.aitdc.model.BackendApi;
import com.aitdc.model.HttpMethod;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * 动态 API 工具回调。
 *
 * <p>将单个 {@link BackendApi} 包装为 Spring AI {@link ToolCallback}，
 * 使大模型能够通过 function calling 调用该后端接口。
 * 调用时通过 {@link TdcApiClient} 转发请求（含 auth header），
 * 返回 center-data 的 JSON 响应。</p>
 *
 * <p>schema 动态生成策略（无独立参数元信息表场景下的兜底方案）：
 * <ol>
 *   <li>路径参数：从 pattern 中解析 {@code {xxx}} 或单段通配 {@code *}，生成 pathParams 字段</li>
 *   <li>查询/请求体参数：用 params 开放对象，由 description 引导模型传参</li>
 *   <li>描述：直接用 backend_api.description，不再硬编码业务说明</li>
 * </ol>
 * </p>
 *
 * @author ai-tdc
 * @date 2026-07-15
 */
public class DynamicApiToolCallback implements ToolCallback {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    /** 匹配 {paramName} 形式的路径参数 */
    private static final Pattern PATH_PARAM_PATTERN = Pattern.compile("\\{([a-zA-Z_][a-zA-Z0-9_]*)\\}");

    /** 匹配单段通配 *（仅作为路径参数占位，非 ** 多段） */
    private static final Pattern WILDCARD_SEGMENT_PATTERN = Pattern.compile("/\\*([^/]|$)");

    private final BackendApi api;
    private final HttpMethod httpMethod;
    private final TdcApiClient tdcApiClient;
    private final String toolName;
    private final String toolDescription;
    private final String inputSchema;
    /** 从 pattern 解析出的路径参数名列表（按出现顺序），用于 call 阶段填充 URL */
    private final List<String> pathParams;

    public DynamicApiToolCallback(BackendApi api, HttpMethod httpMethod, TdcApiClient tdcApiClient) {
        this.api = api;
        this.httpMethod = httpMethod;
        this.tdcApiClient = tdcApiClient;
        this.toolName = generateToolName(api.getPattern(), httpMethod);
        this.pathParams = extractPathParams(api.getPattern());
        this.toolDescription = generateDescription(api, httpMethod, pathParams);
        this.inputSchema = generateInputSchema(httpMethod, pathParams);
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

            // 兼容两种参数格式：
            // 1. {"params": {...}, "pathParams": {...}}  (schema 规范格式)
            // 2. {"plat_id": 86, ...}                     (AI 实际发送的扁平格式)
            JsonNode paramsNode = inputNode.path("params");
            if (!paramsNode.isObject()) {
                paramsNode = inputNode;
            }

            Map<String, String> params = new HashMap<>();
            if (paramsNode.isObject()) {
                paramsNode.fields().forEachRemaining(entry ->
                    params.put(entry.getKey(), entry.getValue().asText()));
            }

            // 提取路径参数值：优先从 pathParams 对象取，没有则从扁平 params 取
            Map<String, String> pathParamValues = new HashMap<>();
            JsonNode pathParamsNode = inputNode.path("pathParams");
            for (String name : pathParams) {
                String value = null;
                if (pathParamsNode.isObject() && pathParamsNode.has(name)) {
                    value = pathParamsNode.get(name).asText();
                } else if (params.containsKey(name)) {
                    value = params.get(name);
                    // 已用作路径参数，不再放到 query/body
                    params.remove(name);
                }
                if (value != null) {
                    pathParamValues.put(name, value);
                }
            }

            // 渲染路径：把 {id} 或 * 替换为实际值
            String path = renderPath(normalizePath(api.getPattern()), pathParamValues);

            String result;
            if (httpMethod == HttpMethod.GET) {
                result = tdcApiClient.get(path, params);
            } else if (httpMethod == HttpMethod.POST) {
                Object body = params.isEmpty() ? Map.of() : params;
                result = tdcApiClient.post(path, body);
            } else if (httpMethod == HttpMethod.PUT) {
                Object body = params.isEmpty() ? Map.of() : params;
                result = tdcApiClient.put(path, body);
            } else if (httpMethod == HttpMethod.DELETE) {
                if (params.isEmpty()) {
                    result = tdcApiClient.delete(path);
                } else {
                    result = tdcApiClient.delete(path, params);
                }
            } else {
                // 其他方法（HEAD/PATCH/OPTIONS）暂不支持，统一走 POST 兜底
                Object body = params.isEmpty() ? Map.of() : params;
                result = tdcApiClient.post(path, body);
            }

            return result != null ? result : "{\"error\": \"无返回数据\"}";
        } catch (Exception e) {
            // 错误归一化由 ToolCallbackEventWrapper 处理，这里抛 RuntimeException 即可
            throw new RuntimeException("调用接口失败: " + e.getMessage(), e);
        }
    }

    /**
     * 规范化 API 路径：去除 /center-data 前缀（因 RestClient baseUrl 已包含），确保以 / 开头。
     */
    private String normalizePath(String pattern) {
        if (pattern == null || pattern.isBlank()) {
            return "/";
        }
        String path = pattern;
        if (path.startsWith("/center-data")) {
            path = path.substring("/center-data".length());
        }
        if (!path.startsWith("/")) {
            path = "/" + path;
        }
        return path;
    }

    /**
     * 渲染路径：将 {paramName} 与单段 * 替换为实际值。
     * 若某路径参数未提供值，保留原占位符（由后端 404 兜底）。
     */
    private String renderPath(String path, Map<String, String> values) {
        // 先替换 {paramName}
        Matcher matcher = PATH_PARAM_PATTERN.matcher(path);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            String name = matcher.group(1);
            String value = values.get(name);
            matcher.appendReplacement(sb, value != null ? Matcher.quoteReplacement(value) : matcher.group(0));
        }
        matcher.appendTail(sb);

        // 再按顺序替换 *（单段通配）
        String result = sb.toString();
        List<String> remainingWildcards = new ArrayList<>();
        Matcher wildcardMatcher = WILDCARD_SEGMENT_PATTERN.matcher(result);
        while (wildcardMatcher.find()) {
            remainingWildcards.add(wildcardMatcher.group());
        }
        for (String wildcard : remainingWildcards) {
            // 按 pathParams 列表顺序填充 *
            for (String name : pathParams) {
                String value = values.get(name);
                if (value != null && result.contains(wildcard)) {
                    result = result.replaceFirst(Pattern.quote(wildcard),
                        "/" + Matcher.quoteReplacement(value) + (wildcard.endsWith("/") ? "/" : ""));
                    break;
                }
            }
        }
        return result;
    }

    /**
     * 从 pattern 解析路径参数名列表。
     * 支持两种形式：
     * - {@code /track/{id}}    → ["id"]
     * - {@code /music/status/*} → ["__wildcard_0"]（命名占位，方便 schema 字段命名）
     */
    private List<String> extractPathParams(String pattern) {
        List<String> names = new ArrayList<>();
        if (pattern == null || pattern.isBlank()) {
            return names;
        }

        Matcher matcher = PATH_PARAM_PATTERN.matcher(pattern);
        while (matcher.find()) {
            names.add(matcher.group(1));
        }

        // 处理单段 *：按出现顺序命名为 __wildcard_0/1/2...
        Matcher wildcardMatcher = WILDCARD_SEGMENT_PATTERN.matcher(pattern);
        int idx = 0;
        while (wildcardMatcher.find()) {
            // 已有命名参数优先，避免与 {xxx} 冲突
            String name = "__wildcard_" + idx;
            idx++;
            if (!names.contains(name)) {
                names.add(name);
            }
        }
        return names;
    }

    /**
     * 从 API pattern + HTTP 方法生成工具名（含方法前缀避免 GET/POST 同路径重名）。
     * GET  /backend/chart/query → tdc_get_backend_chart_query
     */
    private String generateToolName(String pattern, HttpMethod method) {
        String cleaned = pattern.replaceAll("^/+", "").replaceAll("/+", "_");
        cleaned = cleaned.replaceAll("[^a-zA-Z0-9_]", "_");
        return "tdc_" + method.name().toLowerCase() + "_" + cleaned;
    }

    /**
     * 生成工具描述：直接使用 backend_api.description，附加路径参数与请求方法说明。
     * 不再硬编码业务 if-else，参数引导由数据库 description 字段维护。
     */
    private String generateDescription(BackendApi api, HttpMethod method, List<String> pathParams) {
        StringBuilder sb = new StringBuilder();
        String desc = api.getDescription();
        if (desc != null && !desc.isBlank()) {
            sb.append(desc);
        } else {
            sb.append("调用 TDC 后端接口");
        }
        sb.append("。接口路径：").append(api.getPattern());
        sb.append("，请求方法：").append(method.name()).append("。");

        if (!pathParams.isEmpty()) {
            sb.append("路径参数：").append(String.join(", ", pathParams)).append("。");
        }

        sb.append("调用时将查询/请求体参数以 JSON 对象放在 params 字段中传入");
        if (!pathParams.isEmpty()) {
            sb.append("，路径参数可放在 pathParams 字段或直接放在 params 中");
        }
        sb.append("。");
        return sb.toString();
    }

    /**
     * 生成输入 Schema：pathParams + params 两个字段，pathParams 严格定义字段，params 开放。
     */
    private String generateInputSchema(HttpMethod httpMethod, List<String> pathParams) {
        ObjectNode schema = OBJECT_MAPPER.createObjectNode();
        schema.put("type", "object");
        schema.put("additionalProperties", false);

        ObjectNode properties = OBJECT_MAPPER.createObjectNode();

        // pathParams: 严格定义每个路径参数字段
        if (!pathParams.isEmpty()) {
            ObjectNode pathParamsProp = OBJECT_MAPPER.createObjectNode();
            pathParamsProp.put("type", "object");
            pathParamsProp.put("description", "路径参数，URL 中 {xxx} 或 * 位置的值");
            pathParamsProp.put("additionalProperties", false);

            ObjectNode pathParamFields = OBJECT_MAPPER.createObjectNode();
            for (String name : pathParams) {
                ObjectNode field = OBJECT_MAPPER.createObjectNode();
                field.put("type", "string");
                field.put("description", "路径参数 " + name);
                pathParamFields.set(name, field);
            }
            pathParamsProp.set("properties", pathParamFields);

            ArrayNode pathRequired = OBJECT_MAPPER.createArrayNode();
            for (String name : pathParams) {
                pathRequired.add(name);
            }
            pathParamsProp.set("required", pathRequired);

            properties.set("pathParams", pathParamsProp);
        }

        // params: 查询/请求体参数，开放结构（无独立参数元信息表时的兜底，参数引导由 description 维护）
        ObjectNode paramsProperty = OBJECT_MAPPER.createObjectNode();
        paramsProperty.put("type", "object");
        paramsProperty.put("description", "查询参数或请求体参数键值对，具体字段参见工具描述");
        paramsProperty.put("additionalProperties", true);
        properties.set("params", paramsProperty);

        schema.set("properties", properties);

        // pathParams 有则必填，params 可选（某些接口无 query/body 参数）
        ArrayNode required = OBJECT_MAPPER.createArrayNode();
        if (!pathParams.isEmpty()) {
            required.add("pathParams");
        }
        if (!required.isEmpty()) {
            schema.set("required", required);
        }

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
