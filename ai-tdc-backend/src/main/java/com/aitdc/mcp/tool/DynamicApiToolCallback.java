package com.aitdc.mcp.tool;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import com.aitdc.client.TdcApiClient;
import com.aitdc.context.AuthContextHolder;
import com.aitdc.context.ChatContextHolder;
import com.aitdc.dto.ApiEndpointMetadata;
import com.aitdc.dto.ApiParamMetadata;
import com.aitdc.dto.ToolApiResponse;
import com.aitdc.dto.ToolRegistryEntry;
import com.aitdc.model.ChatAttachment;
import com.aitdc.model.HttpMethod;
import com.aitdc.service.document.ChatAttachmentService;
import com.aitdc.util.ControlCharSanitizer;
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

    private static final Logger log = LoggerFactory.getLogger(DynamicApiToolCallback.class);

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    /** 匹配 {paramName} 形式的路径参数 */
    private static final Pattern PATH_PARAM_PATTERN = Pattern.compile("\\{([a-zA-Z_][a-zA-Z0-9_]*)\\}");

    /** 匹配单段通配 *（仅作为路径参数占位，非 ** 多段） */
    private static final Pattern WILDCARD_SEGMENT_PATTERN = Pattern.compile("/\\*([^/]|$)");

    /** 接口返回文件的保存大小上限（20MB），超限不上传直接报错 */
    private static final int MAX_FILE_BYTES = 20 * 1024 * 1024;

    /** 附件下载相对路径模板（对齐 DocumentTools，走后端代理接口鉴权下载） */
    private static final String DOWNLOAD_URL_TEMPLATE = "/ai-tdc/chat/attachments/%d/download";

    private final Integer apiId;
    private final String path;
    private final HttpMethod httpMethod;
    private final TdcApiClient tdcApiClient;
    private final ChatAttachmentService attachmentService;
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
        this(entry, httpMethod, tdcApiClient, paramMetadata, paramDesc, null);
    }

    /**
     * 完整构造器：attachmentService 用于把 export 类接口的文件流响应保存为会话附件。
     * 传 null 时（部分测试/无文档场景）文件流响应返回错误 JSON 兜底，不中断调用链。
     */
    public DynamicApiToolCallback(ToolRegistryEntry entry, HttpMethod httpMethod,
            TdcApiClient tdcApiClient, List<ApiParamMetadata> paramMetadata,
            Map<String, String> paramDesc, ChatAttachmentService attachmentService) {
        this.apiId = entry.getApiId();
        this.path = entry.getPath();
        this.httpMethod = httpMethod;
        this.tdcApiClient = tdcApiClient;
        this.attachmentService = attachmentService;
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

            // 提取 fields 字段裁剪声明（通用参数，不透传给下游接口）：
            // 兼容 schema 规范格式顶层 fields 与扁平/call_tool 模式 params 内 fields
            List<String> fields = extractFields(inputNode, params);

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

            // 统一交换：content-type 分流，JSON 文本走原链路，文件流保存为附件回传下载 URL
            ToolApiResponse response = callEndpoint(renderedPath, params);
            if (response.file()) {
                return saveFileResponse(response);
            }

            String result = response.text();
            // 文本兜底清洗：移除 NUL/控制字符，防下游 jsonb/text 落库失败
            result = result == null ? null : ControlCharSanitizer.sanitize(result);
            // fields 投影：模型显式声明所需字段时，对返回 JSON 的列表元素做字段过滤，
            // 大幅缩减结果体积（等价于让模型按需"点菜"，规避全局字符预算截断）
            result = applyFieldsProjection(result, fields);
            return result != null ? result : "{\"error\": \"无返回数据\"}";
        } catch (Exception e) {
            // 错误归一化由 ToolCallbackEventWrapper 处理，这里抛 RuntimeException 即可
            throw new RuntimeException("调用接口失败: " + e.getMessage(), e);
        }
    }

    /**
     * 提取 fields 字段裁剪声明，并从透传参数中剔除（fields 是 ai-tdc 工具层通用参数，
     * center-data 接口不认识它，透传会造成多余 query/body 参数）。
     *
     * <p>兼容三种传法：顶层 fields（直挂规范格式）、params 内 fields（扁平格式/
     * call_tool 元工具模式）、逗号分隔字符串。空/非法声明返回 null 表示不裁剪。</p>
     */
    private List<String> extractFields(JsonNode inputNode, Map<String, Object> params) {
        JsonNode fieldsNode = inputNode.path("fields");
        if (fieldsNode.isMissingNode() && params.containsKey("fields")) {
            // params 内声明：先取出再从透传参数移除
            Object raw = params.remove("fields");
            fieldsNode = OBJECT_MAPPER.valueToTree(raw);
        }
        if (!fieldsNode.isArray() && !fieldsNode.isTextual()) {
            return null;
        }
        List<String> fields = new ArrayList<>();
        if (fieldsNode.isTextual()) {
            // 逗号分隔字符串兜底：模型偶尔传 "a,b" 而非数组
            for (String part : fieldsNode.asText().split(",")) {
                if (!part.isBlank()) {
                    fields.add(part.trim());
                }
            }
        } else {
            fieldsNode.forEach(item -> {
                String name = item.asText(null);
                if (name != null && !name.isBlank()) {
                    fields.add(name.trim());
                }
            });
        }
        return fields.isEmpty() ? null : fields;
    }

    /**
     * 对返回 JSON 做 fields 投影：递归遍历所有"元素为对象"的数组，元素仅保留声明字段
     * （保持原键序），其余结构（code/msg/data.total/stat 汇总等）原样保留。
     *
     * <p>解析失败或未声明 fields 时原样返回，投影永不破坏调用链。</p>
     */
    private String applyFieldsProjection(String result, List<String> fields) {
        if (result == null || fields == null || fields.isEmpty()) {
            return result;
        }
        try {
            JsonNode root = OBJECT_MAPPER.readTree(result);
            projectNode(root, new HashSet<>(fields));
            return OBJECT_MAPPER.writeValueAsString(root);
        } catch (Exception e) {
            log.warn("fields projection failed, return raw result: {}", e.getMessage());
            return result;
        }
    }

    /** 递归投影：数组元素为对象时仅保留 fields 声明的键；对象/数组继续下钻 */
    private void projectNode(JsonNode node, Set<String> fields) {
        if (node == null) {
            return;
        }
        if (node.isArray()) {
            for (JsonNode item : node) {
                if (item.isObject()) {
                    retainFields(item, fields);
                } else {
                    projectNode(item, fields);
                }
            }
            return;
        }
        if (node.isObject()) {
            node.forEach(child -> projectNode(child, fields));
        }
    }

    /** 原地移除对象中不在保留清单内的字段（含嵌套结构一并裁掉） */
    private void retainFields(JsonNode objectNode, Set<String> fields) {
        List<String> toRemove = new ArrayList<>();
        objectNode.fieldNames().forEachRemaining(name -> {
            if (!fields.contains(name)) {
                toRemove.add(name);
            }
        });
        ((ObjectNode) objectNode).remove(toRemove);
    }

    /**
     * 按注册中心的 HTTP 方法发起统一交换。
     *
     * <p>参数形态与原 get/post/put/delete 分支一致：GET/DELETE 走 query 拍平，
     * POST/PUT 走原始 params 对象保留 JSON 结构（空对象传 Map.of() 兜底），
     * 其余方法（HEAD/PATCH/OPTIONS）统一 POST 兜底。</p>
     */
    private ToolApiResponse callEndpoint(String renderedPath, Map<String, Object> params) {
        return switch (httpMethod) {
            case GET -> tdcApiClient.exchangeForTool(HttpMethod.GET, renderedPath,
                toQueryParams(params), null);
            case POST -> tdcApiClient.exchangeForTool(HttpMethod.POST, renderedPath,
                null, params.isEmpty() ? Map.of() : params);
            case PUT -> tdcApiClient.exchangeForTool(HttpMethod.PUT, renderedPath,
                null, params.isEmpty() ? Map.of() : params);
            case DELETE -> tdcApiClient.exchangeForTool(HttpMethod.DELETE, renderedPath,
                toQueryParams(params), null);
            default -> tdcApiClient.exchangeForTool(HttpMethod.POST, renderedPath,
                null, params.isEmpty() ? Map.of() : params);
        };
    }

    /**
     * 保存文件流响应为会话附件并回传下载元数据（C 方案）。
     *
     * <p>export 类接口的字节流不再塞给模型（模型读不懂且 \u0000 会炸历史落库），
     * 而是上传 FastDFS + 写 ai_td_chat_attachment，回传 attachment_id/download_url，
     * 模型在回答里给用户可点击的下载链接。</p>
     */
    private String saveFileResponse(ToolApiResponse response) {
        if (attachmentService == null) {
            return "{\"error\": \"接口返回文件流但附件服务不可用，无法保存\"}";
        }
        if (response.bytes() == null || response.bytes().length == 0) {
            return "{\"error\": \"接口返回空文件\"}";
        }
        if (response.bytes().length > MAX_FILE_BYTES) {
            return "{\"error\": \"接口返回文件超过 20MB 上限，未保存，请缩小查询范围后重试\"}";
        }
        try {
            String fileName = withExtension(response);
            String fileType = resolveFileType(response);
            Integer ctxUserId = AuthContextHolder.getUserId();
            ChatAttachment attachment = attachmentService.saveAttachment(fileName, fileType,
                response.bytes(), ChatContextHolder.getSessionId(), ChatContextHolder.getTurnId(),
                ctxUserId == null ? null : ctxUserId.longValue(), ChatAttachmentService.SOURCE_AI_GENERATED);
            return buildFileResultJson(attachment, response.bytes().length);
        } catch (Exception e) {
            // 保存失败不中断调用链：返回结构化错误让模型感知并重试或换路径
            log.error("Save tool file response failed: path={}, size={}", path,
                response.bytes() == null ? 0 : response.bytes().length, e);
            ObjectNode node = OBJECT_MAPPER.createObjectNode();
            node.put("error", "文件保存失败: " + e.getMessage());
            return node.toString();
        }
    }

    /**
     * 文件名补扩展名：Content-Disposition 解析名无后缀时按 content-type 推断补齐，
     * 保证前端展示与 FastDFS 存储扩展名可读。
     */
    private String withExtension(ToolApiResponse response) {
        String name = response.fileName();
        String ext = resolveFileType(response);
        if (name != null && name.lastIndexOf('.') >= 0) {
            return name;
        }
        return (name == null || name.isBlank() ? "export" : name) + "." + ext;
    }

    /** 推断文件类型：content-type 映射优先（xlsx/pdf/docx/zip），兜底 bin */
    private String resolveFileType(ToolApiResponse response) {
        String ct = response.contentType();
        if (ct != null) {
            String lower = ct.toLowerCase();
            if (lower.contains("spreadsheetml.sheet")) {
                return "xlsx";
            }
            if (lower.contains("ms-excel")) {
                return "xls";
            }
            if (lower.contains("pdf")) {
                return "pdf";
            }
            if (lower.contains("wordprocessingml")) {
                return "docx";
            }
            if (lower.contains("zip")) {
                return "zip";
            }
        }
        return "bin";
    }

    /** 构造文件响应结果 JSON：字段口径对齐 DocumentTools.buildResultJson */
    private String buildFileResultJson(ChatAttachment attachment, int fileSize) {
        try {
            ObjectNode node = OBJECT_MAPPER.createObjectNode();
            node.put("attachment_id", attachment.getId());
            node.put("file_name", attachment.getFileName());
            node.put("file_type", attachment.getFileType());
            node.put("file_size", fileSize);
            node.put("download_url", String.format(DOWNLOAD_URL_TEMPLATE, attachment.getId()));
            node.put("message", "接口返回文件已保存为附件，可直接下载");
            return OBJECT_MAPPER.writeValueAsString(node);
        } catch (Exception e) {
            return "{\"message\": \"文件已保存\"}";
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

        // fields 通用参数：字段裁剪声明（数组元素仅保留声明字段），工具层统一支持，
        // 用于结果超长时精简返回（schema additionalProperties=false 须显式声明模型才可见）
        ObjectNode fieldsProp = OBJECT_MAPPER.createObjectNode();
        fieldsProp.put("type", "array");
        fieldsProp.put("description",
            "可选。字段裁剪列表：返回 JSON 中所有列表元素仅保留这些字段（如 [\"track_name\",\"curr_est_rev\"]），"
                + "结果超长时先传此参数精简再重试，非列表结构（total/stat 等汇总）不受影响");
        ObjectNode fieldsItems = OBJECT_MAPPER.createObjectNode();
        fieldsItems.put("type", "string");
        fieldsProp.set("items", fieldsItems);
        properties.set("fields", fieldsProp);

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
