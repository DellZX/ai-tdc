package com.aitdc.mcp.tool;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import com.aitdc.client.TdcApiClient;
import com.aitdc.dto.ApiEndpointMetadata;
import com.aitdc.dto.ApiParamMetadata;
import com.aitdc.dto.ToolRegistryEntry;
import com.aitdc.model.HttpMethod;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * 动态 API 工具回调：注册中心条目（ai_td_tool_registry）包装为 Spring AI {@link ToolCallback}。
 *
 * <p>调用定义（工具名/描述/路径/HTTP 方法）全部来自注册中心条目——运行时
 * 与 backend_api 完全隔离；调用时通过 {@link TdcApiClient} 转发请求（含 auth header），
 * 返回 center-data 的 JSON 响应。</p>
 *
 * <p>schema 生成策略（三级融合）：
 * <ol>
 *   <li>param_desc（注册中心，manual/ai 生成）：逐参数 description 注入，优先级最高</li>
 *   <li>反射元数据（{@link ApiEndpointMetadata}）：params 按参数元数据生成精确字段
 *       （类型/必填），additionalProperties=false；路径参数仍走 pathParams</li>
 *   <li>无元数据：路径参数解析 {xxx}/通配生成 pathParams，params 开放对象兜底</li>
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

    private final Integer apiId;
    private final String path;
    private final HttpMethod httpMethod;
    private final TdcApiClient tdcApiClient;
    private final String toolName;
    private final String toolDescription;
    private final String inputSchema;
    /** 从 pattern 解析出的路径参数名列表（按出现顺序），用于 call 阶段填充 URL */
    private final List<String> pathParams;
    /** center-data 反射元数据参数清单；空列表表示无元数据（降级开放 schema） */
    private final List<ApiParamMetadata> paramMetadata;
    /** 注册中心人工/AI 维护的参数描述（param_desc），search_tools 结果展示用 */
    private final Map<String, String> paramDesc;

    public DynamicApiToolCallback(ToolRegistryEntry entry, HttpMethod httpMethod,
            TdcApiClient tdcApiClient, List<ApiParamMetadata> paramMetadata) {
        this(entry, httpMethod, tdcApiClient, paramMetadata, Map.of());
    }

    /**
     * 全参构造器：paramDesc 为注册中心人工/AI 维护的参数描述（优先注入 schema 字段 description）。
     */
    public DynamicApiToolCallback(ToolRegistryEntry entry, HttpMethod httpMethod,
            TdcApiClient tdcApiClient, List<ApiParamMetadata> paramMetadata,
            Map<String, String> paramDesc) {
        this.apiId = entry.getApiId();
        this.path = entry.getPath();
        this.httpMethod = httpMethod;
        this.tdcApiClient = tdcApiClient;
        this.paramMetadata = paramMetadata == null ? List.of() : paramMetadata;
        this.paramDesc = paramDesc == null ? Map.of() : paramDesc;
        String toolName = entry.getToolName();
        this.toolName = toolName == null || toolName.isBlank()
            ? generateToolName(path, httpMethod) : toolName;
        this.pathParams = extractPathParams(path);
        this.toolDescription = generateDescription(entry, httpMethod, pathParams);
        this.inputSchema = injectParamDescriptions(
            generateInputSchema(httpMethod, pathParams), paramDesc);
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

            Map<String, Object> params = new LinkedHashMap<>();
            if (paramsNode.isObject()) {
                paramsNode.fields().forEachRemaining(entry -> {
                    JsonNode value = entry.getValue();
                    // null 值直接丢弃,避免把 query 参数拼成 "key=null"
                    if (value == null || value.isNull()) {
                        return;
                    }
                    params.put(entry.getKey(), toJavaValue(value));
                });
            }

            // 提取路径参数值：优先从 pathParams 对象取，没有则从扁平 params 取
            Map<String, String> pathParamValues = new HashMap<>();
            JsonNode pathParamsNode = inputNode.path("pathParams");
            for (String name : pathParams) {
                String value = null;
                if (pathParamsNode.isObject() && pathParamsNode.has(name)) {
                    value = flattenQueryValue(toJavaValue(pathParamsNode.get(name)));
                } else if (params.containsKey(name)) {
                    // 已用作路径参数，不再放到 query/body
                    value = flattenQueryValue(params.remove(name));
                }
                if (value != null && !value.isEmpty()) {
                    pathParamValues.put(name, value);
                }
            }

            // 渲染路径：把 {id} 或 * 替换为实际值
            String renderedPath = renderPath(normalizePath(path), pathParamValues);

            String result;
            if (httpMethod == HttpMethod.GET) {
                result = tdcApiClient.get(renderedPath, toQueryParams(params));
            } else if (httpMethod == HttpMethod.POST) {
                // body 保留 JSON 结构:数组/对象原样传给 center-data,不再拍平成字符串
                Object body = params.isEmpty() ? Map.of() : params;
                result = tdcApiClient.post(renderedPath, body);
            } else if (httpMethod == HttpMethod.PUT) {
                Object body = params.isEmpty() ? Map.of() : params;
                result = tdcApiClient.put(renderedPath, body);
            } else if (httpMethod == HttpMethod.DELETE) {
                Map<String, String> queryParams = toQueryParams(params);
                if (queryParams.isEmpty()) {
                    result = tdcApiClient.delete(renderedPath);
                } else {
                    result = tdcApiClient.delete(renderedPath, queryParams);
                }
            } else {
                // 其他方法（HEAD/PATCH/OPTIONS）暂不支持，统一走 POST 兜底
                Object body = params.isEmpty() ? Map.of() : params;
                result = tdcApiClient.post(renderedPath, body);
            }

            return result != null ? result : "{\"error\": \"无返回数据\"}";
        } catch (Exception e) {
            // 错误归一化由 ToolCallbackEventWrapper 处理，这里抛 RuntimeException 即可
            throw new RuntimeException("调用接口失败: " + e.getMessage(), e);
        }
    }

    /**
     * 把模型传入的参数节点转为 Java 值:标量统一转文本,数组/对象保留 JSON 结构。
     *
     * <p>此前所有值统一 {@code asText()} 拍平,JSON 数组会被静默碾成空串,
     * 导致 {@code sp_id_arr: [112]} 这类多选参数过滤条件凭空丢失(2026-10-13 事故)。</p>
     */
    private Object toJavaValue(JsonNode node) {
        if (node.isValueNode()) {
            return node.asText();
        }
        // 数组/对象保留结构:POST/PUT body 按原 JSON 传递,query 阶段再拍平
        return OBJECT_MAPPER.convertValue(node, Object.class);
    }

    /**
     * 把参数值拍平成 query string 可用的字符串:
     * 数组拍成逗号分隔(Spring 的 List/Set 绑定可直接解析 {@code sp_id_arr=112,113}),
     * 对象转 JSON 字符串兜底,标量按文本输出。
     */
    private String flattenQueryValue(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof List<?> list) {
            StringBuilder joined = new StringBuilder();
            for (Object element : list) {
                if (joined.length() > 0) {
                    joined.append(',');
                }
                joined.append(element);
            }
            return joined.toString();
        }
        if (value instanceof Map) {
            try {
                return OBJECT_MAPPER.writeValueAsString(value);
            } catch (Exception e) {
                return String.valueOf(value);
            }
        }
        return String.valueOf(value);
    }

    /**
     * 组装 query 参数:值为空的键直接跳过
     * (空数组/空串拼成 {@code key=} 对 Spring 的 List/Set 绑定会 400,且过滤无意义)。
     */
    private Map<String, String> toQueryParams(Map<String, Object> params) {
        Map<String, String> query = new LinkedHashMap<>();
        params.forEach((key, value) -> {
            String flattened = flattenQueryValue(value);
            if (!flattened.isEmpty()) {
                query.put(key, flattened);
            }
        });
        return query;
    }

    /**
     * 规范化 API 路径：去除 /center-data 前缀（因 RestClient baseUrl 已包含），确保以 / 开头。
     */
    private String normalizePath(String pattern) {
        if (pattern == null || pattern.isBlank()) {
            return "/";
        }
        String normalized = pattern;
        if (normalized.startsWith("/center-data")) {
            normalized = normalized.substring("/center-data".length());
        }
        if (!normalized.startsWith("/")) {
            normalized = "/" + normalized;
        }
        return normalized;
    }

    /**
     * 渲染路径：将 {paramName} 与单段 * 替换为实际值。
     * 若某路径参数未提供值，保留原占位符（由后端 404 兜底）。
     */
    private String renderPath(String normalizedPath, Map<String, String> values) {
        // 先替换 {paramName}
        Matcher matcher = PATH_PARAM_PATTERN.matcher(normalizedPath);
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
    public static String generateToolName(String pattern, HttpMethod method) {
        String cleaned = pattern.replaceAll("^/+", "").replaceAll("/+", "_");
        cleaned = cleaned.replaceAll("[^a-zA-Z0-9_]", "_");
        return "tdc_" + method.name().toLowerCase() + "_" + cleaned;
    }

    /**
     * 生成工具描述：以注册中心 description 为主文本（manual/ai 内容优先，由同步与覆盖规则保证），
     * 附加路径参数与请求方法说明；参数引导由 input schema 维护。
     */
    private String generateDescription(ToolRegistryEntry entry, HttpMethod method, List<String> pathParams) {
        StringBuilder sb = new StringBuilder();
        String desc = entry.getDescription();
        if (desc != null && !desc.isBlank()) {
            sb.append(desc);
        } else {
            sb.append("调用 TDC 后端接口");
        }
        sb.append("。接口路径：").append(path);
        sb.append("，请求方法：").append(method.name()).append("。");

        if (!pathParams.isEmpty()) {
            sb.append("路径参数：").append(String.join(", ", pathParams)).append("。");
        }

        // 有精确元数据时 schema 已含字段定义，引导语简化；无元数据时强调把参数塞进 params
        if (!paramMetadata.isEmpty()) {
            sb.append("查询/请求体参数按 input schema 的 params 字段结构传入，字段类型与必填性以 schema 为准。");
        } else {
            sb.append("调用时将查询/请求体参数以 JSON 对象放在 params 字段中传入");
        }
        if (!pathParams.isEmpty() && paramMetadata.isEmpty()) {
            sb.append("，路径参数可放在 pathParams 字段或直接放在 params 中");
        }
        if (paramMetadata.isEmpty()) {
            sb.append("。");
        }
        return sb.toString();
    }

    /**
     * 生成输入 Schema：pathParams 严格定义；params 按是否有反射元数据分两级
     * （有元数据 → 逐参数精确字段 + additionalProperties=false；无元数据 → 开放对象兜底）。
     */
    private String generateInputSchema(HttpMethod httpMethod, List<String> pathParams) {
        ObjectNode schema = OBJECT_MAPPER.createObjectNode();
        schema.put("type", "object");
        schema.put("additionalProperties", false);

        // 元数据中的路径参数（in=path）与非路径参数分离；无元数据时走 pattern 解析兜底
        List<ApiParamMetadata> metaPathParams = new ArrayList<>();
        List<ApiParamMetadata> metaValueParams = new ArrayList<>();
        for (ApiParamMetadata param : paramMetadata) {
            if ("path".equals(param.in())) {
                metaPathParams.add(param);
            } else {
                metaValueParams.add(param);
            }
        }
        ObjectNode properties = OBJECT_MAPPER.createObjectNode();

        // pathParams: 严格定义每个路径参数字段（优先元数据，缺哪个用 pattern 解析结果补）
        List<String> effectivePathParams = new ArrayList<>(pathParams);
        for (ApiParamMetadata param : metaPathParams) {
            if (!effectivePathParams.contains(param.name())) {
                effectivePathParams.add(param.name());
            }
        }
        if (!effectivePathParams.isEmpty()) {
            ObjectNode pathParamsProp = OBJECT_MAPPER.createObjectNode();
            pathParamsProp.put("type", "object");
            pathParamsProp.put("description", "路径参数，URL 中 {xxx} 或 * 位置的值");
            pathParamsProp.put("additionalProperties", false);

            ObjectNode pathParamFields = OBJECT_MAPPER.createObjectNode();
            ArrayNode pathRequired = OBJECT_MAPPER.createArrayNode();
            for (String name : effectivePathParams) {
                ObjectNode field = OBJECT_MAPPER.createObjectNode();
                field.put("type", "string");
                field.put("description", "路径参数 " + name);
                pathParamFields.set(name, field);
                pathRequired.add(name);
            }
            pathParamsProp.set("properties", pathParamFields);
            pathParamsProp.set("required", pathRequired);
            properties.set("pathParams", pathParamsProp);
        }

        // params: 查询/请求体参数
        if (!metaValueParams.isEmpty()) {
            // 有元数据：逐参数生成精确 schema
            ObjectNode paramsProperty = OBJECT_MAPPER.createObjectNode();
            paramsProperty.put("type", "object");
            paramsProperty.put("description", "查询/请求体参数，字段结构如下");
            paramsProperty.put("additionalProperties", false);

            ObjectNode paramFields = OBJECT_MAPPER.createObjectNode();
            ArrayNode paramRequired = OBJECT_MAPPER.createArrayNode();
            for (ApiParamMetadata param : metaValueParams) {
                paramFields.set(param.name(), buildParamField(param));
                if (param.required()) {
                    paramRequired.add(param.name());
                }
            }
            paramsProperty.set("properties", paramFields);
            if (!paramRequired.isEmpty()) {
                paramsProperty.set("required", paramRequired);
            }
            properties.set("params", paramsProperty);
        } else {
            // 无元数据：开放结构兜底，参数引导由 description 维护
            ObjectNode paramsProperty = OBJECT_MAPPER.createObjectNode();
            paramsProperty.put("type", "object");
            paramsProperty.put("description", "查询参数或请求体参数键值对，具体字段参见工具描述");
            paramsProperty.put("additionalProperties", true);
            properties.set("params", paramsProperty);
        }

        schema.set("properties", properties);

        // pathParams 有则必填，params 可选（某些接口无 query/body 参数）
        ArrayNode required = OBJECT_MAPPER.createArrayNode();
        if (!effectivePathParams.isEmpty()) {
            required.add("pathParams");
        }
        if (!required.isEmpty()) {
            schema.set("required", required);
        }

        return schema.toString();
    }

    /**
     * 把注册中心 param_desc 注入 schema 的参数 description：
     * 优先注入 properties.params.properties（动态工具规范结构），
     * 无 params 嵌套时注入顶层 properties；仅覆盖已存在字段，不新增字段。
     * 解析失败回退原 schema，注入永不破坏调用链。
     */
    private String injectParamDescriptions(String originalSchema, Map<String, String> paramDesc) {
        if (paramDesc == null || paramDesc.isEmpty()) {
            return originalSchema;
        }
        try {
            JsonNode root = OBJECT_MAPPER.readTree(originalSchema);
            JsonNode properties = root.path("properties");

            JsonNode target = properties.path("params").path("properties");
            if (!target.isObject()) {
                target = properties;
            }
            if (!target.isObject()) {
                return originalSchema;
            }

            int injected = 0;
            for (Map.Entry<String, String> param : paramDesc.entrySet()) {
                JsonNode field = target.get(param.getKey());
                if (field instanceof ObjectNode fieldNode) {
                    fieldNode.put("description", param.getValue());
                    injected++;
                }
            }
            if (injected == 0) {
                return originalSchema;
            }
            return OBJECT_MAPPER.writeValueAsString(root);
        } catch (Exception e) {
            return originalSchema;
        }
    }

    /**
     * 按元数据生成单个参数的 JSON Schema 字段：类型 + 位置/约束 description + 默认值。
     */
    private ObjectNode buildParamField(ApiParamMetadata param) {
        ObjectNode field = OBJECT_MAPPER.createObjectNode();
        writeTypeSchema(field, param.type() == null ? "string" : param.type());

        StringBuilder desc = new StringBuilder();
        if (param.in() != null && !param.in().isEmpty()) {
            desc.append("[").append(param.in()).append("] ");
        }
        if (param.description() != null && !param.description().isEmpty()) {
            desc.append(param.description());
        }
        if (desc.length() > 0) {
            field.put("description", desc.toString());
        }
        if (param.defaultValue() != null && !param.defaultValue().isEmpty()) {
            field.put("default", param.defaultValue());
        }
        return field;
    }

    /**
     * 把 center-data 类型标签写入 JSON Schema 节点（支持 array[元素] 与 enum(v1|v2)）。
     */
    private void writeTypeSchema(ObjectNode node, String type) {
        if (type.startsWith("array[")) {
            node.put("type", "array");
            String elementType = type.substring("array[".length(), type.length() - 1);
            ObjectNode items = OBJECT_MAPPER.createObjectNode();
            writeTypeSchema(items, elementType);
            node.set("items", items);
            return;
        }
        if (type.startsWith("enum(")) {
            node.put("type", "string");
            ArrayNode enumValues = node.putArray("enum");
            for (String value : type.substring("enum(".length(), type.length() - 1).split("\\|")) {
                enumValues.add(value);
            }
            return;
        }
        switch (type) {
            case "integer" -> node.put("type", "integer");
            case "number" -> node.put("type", "number");
            case "boolean" -> node.put("type", "boolean");
            case "string(date)" -> {
                node.put("type", "string");
                node.put("format", "date");
            }
            case "string(date-time)" -> {
                node.put("type", "string");
                node.put("format", "date-time");
            }
            case "file" -> {
                node.put("type", "string");
                node.put("format", "binary");
            }
            case "object" -> node.put("type", "object");
            default -> node.put("type", "string");
        }
    }

    /** 获取工具名 */
    public String getToolName() {
        return toolName;
    }

    /** 获取工具描述 */
    public String getToolDescription() {
        return toolDescription;
    }

    /** 获取关联的 backend_api.id（ToolCatalog 建立注册中心向量行映射用） */
    public Integer getApiId() {
        return apiId;
    }

    /** 获取接口路径（含 /center-data 前缀与 {param} 占位） */
    public String getPath() {
        return path;
    }

    /** 获取 HTTP 方法 */
    public HttpMethod getHttpMethod() {
        return httpMethod;
    }

    /**
     * 生成扁平参数说明（name → 描述文本），供 search_tools 结果展示：
     * 注册中心 param_desc（人工/AI 维护）优先，缺失的参数由反射元数据补位
     * （类型/必填/默认值/位置）。解决动态工具参数说明模型不可见、只能凭空猜参数名的问题。
     *
     * @return 参数说明节点；无任何参数信息时为空对象
     */
    public ObjectNode buildParamGuide() {
        ObjectNode guide = OBJECT_MAPPER.createObjectNode();

        // 反射元数据补位：param_desc 未覆盖的参数至少给出类型/必填信息
        for (ApiParamMetadata param : paramMetadata) {
            StringBuilder desc = new StringBuilder();
            if (param.in() != null && !param.in().isEmpty()) {
                desc.append("[").append(param.in()).append("] ");
            }
            desc.append(param.type() == null ? "string" : param.type());
            if (param.required()) {
                desc.append("，必填");
            }
            if (param.defaultValue() != null && !param.defaultValue().isEmpty()) {
                desc.append("，默认 ").append(param.defaultValue());
            }
            if (param.description() != null && !param.description().isEmpty()) {
                desc.append("。").append(param.description());
            }
            guide.set(param.name(), guide.textNode(desc.toString()));
        }

        // 注册中心 param_desc 人工优先：覆盖同名补位项，并补充元数据缺失的参数
        paramDesc.forEach((name, desc) -> guide.put(name, desc));
        return guide;
    }
}
