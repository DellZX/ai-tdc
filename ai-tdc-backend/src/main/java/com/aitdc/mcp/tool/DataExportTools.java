package com.aitdc.mcp.tool;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.client.TdcApiClient;
import com.aitdc.context.AuthContextHolder;
import com.aitdc.context.ChatContextHolder;
import com.aitdc.dto.ExcelSheetData;
import com.aitdc.dto.ToolApiResponse;
import com.aitdc.dto.ToolRegistryEntry;
import com.aitdc.model.ChatAttachment;
import com.aitdc.model.HttpMethod;
import com.aitdc.service.document.ChatAttachmentService;
import com.aitdc.service.document.DocumentRenderService;
import com.aitdc.service.mcp.ToolRegistryStore;
import com.aitdc.service.permission.BackendOperationService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * 服务端数据导出工具：模型只传"接口路径 + 查询参数"，由本工具在服务端
 * 分页拉取全量数据并直接渲染 Excel 附件，明细数据不经过模型上下文。
 *
 * <p>设计动机（事故 session 12ad3134）：模型此前导出 TOP200 时，要先分页拉全量进上下文、
 * 再手拼 generateExcelDocument 的 rows——同一批数据在模型上下文里烧两遍，
 * 既撞 5 万字符截断预算又把最终回答挤截断。本工具对齐业界"查询 → 服务端出文件 →
 * 模型只拿 preview + download_url"的标准模式：数据走管道不走模型。</p>
 *
 * <p>安全边界：接口必须在注册中心（ai_td_tool_registry）启用，且当前用户
 * authorities 与条目 operation_names 有交集（与 DynamicToolService 权限口径一致），
 * 权限校验失败一律拒绝（fail-closed）。</p>
 *
 * @author ai-tdc
 * @date 2026-10-27
 */
@Component
public class DataExportTools {

    private static final Logger log = LoggerFactory.getLogger(DataExportTools.class);

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    /** 附件下载相对路径模板（对齐 DocumentTools，走后端代理接口鉴权下载） */
    private static final String DOWNLOAD_URL_TEMPLATE = "/ai-tdc/chat/attachments/%d/download";

    /** 单页拉取行数：center-data 列表接口 page_size 上限 500 内的安全值 */
    private static final int PAGE_SIZE = 500;

    /** 分页页数硬上限（500 行/页 × 200 页 = 10 万行防御值，防接口分页失效死循环） */
    private static final int MAX_PAGES = 200;

    /** 默认最大导出行数 */
    private static final int DEFAULT_MAX_ROWS = 5000;

    /** 最大导出行数硬上限 */
    private static final int HARD_MAX_ROWS = 20000;

    /** 分页拉取的时间预算：留约 5s 给 Excel 渲染与 FastDFS 上传，避免撞 30s 工具超时 */
    private static final long PULL_TIME_BUDGET_MS = 25_000L;

    /** 预览规模上限：10 行 × 8 列 × 60 字符，控制返回给模型的 JSON 体积 */
    private static final int PREVIEW_ROWS = 10;

    private static final int PREVIEW_COLS = 8;

    private static final int PREVIEW_CELL_CHARS = 60;

    /** 列数上限：防脏数据撑爆表头 */
    private static final int MAX_COLUMNS = 50;

    private final TdcApiClient tdcApiClient;
    private final ToolRegistryStore toolRegistryStore;
    private final BackendOperationService backendOperationService;
    private final DocumentRenderService renderService;
    private final ChatAttachmentService attachmentService;

    public DataExportTools(TdcApiClient tdcApiClient,
                           ToolRegistryStore toolRegistryStore,
                           BackendOperationService backendOperationService,
                           DocumentRenderService renderService,
                           ChatAttachmentService attachmentService) {
        this.tdcApiClient = tdcApiClient;
        this.toolRegistryStore = toolRegistryStore;
        this.backendOperationService = backendOperationService;
        this.renderService = renderService;
        this.attachmentService = attachmentService;
    }

    @Tool(description = "服务端全量数据导出 Excel(.xlsx)：按接口路径与查询条件自动分页拉取全量数据并生成附件，"
            + "明细数据不进入对话上下文。当用户需要全量明细清单或 Excel 导出（如 TOP200/榜单/监控清单导出）时"
            + "必须优先使用本工具，替代 call_tool 分页拉取后手拼 generateExcelDocument 的方式。"
            + "接口必须是已注册的 center-data 列表查询接口（返回 {code,msg,data:{total,list}} 结构），"
            + "且当前用户需有该接口权限。返回行数、列名、前 10 行预览与附件下载链接。")
    public String exportData(
            @ToolParam(description = "文件名，不含扩展名") String fileName,
            @ToolParam(description = "center-data 接口路径，必须先用 search_tools 检索目标列表接口、取其 path 字段传入，禁止凭记忆编造路径") String apiPath,
            @ToolParam(required = false, description = "查询/请求体参数 JSON 对象字符串，如 {\"plat_id\":86,\"query_date_start\":\"2026-01-01\"}；"
                    + "page_num/page_size 由本工具自动分页控制，无需传入") String paramsJson,
            @ToolParam(required = false, description = "可选，Excel 列字段白名单，JSON 数组或逗号分隔字符串，"
                    + "如 [\"song_name\",\"qq_favorite_count\"]；不传时导出全部字段") String fields,
            @ToolParam(required = false, description = "可选，HTTP 方法，默认 GET，仅 POST 接口需要传") String httpMethod,
            @ToolParam(required = false, description = "可选，最大导出行数，默认 5000，上限 20000") Integer maxRows) {
        try {
            int effectiveMaxRows = resolveMaxRows(maxRows);
            ToolRegistryEntry entry = resolveEntry(apiPath, httpMethod);
            if (entry == null) {
                return buildErrorJson("接口未注册或非列表查询接口: " + apiPath);
            }
            String permissionError = checkPermission(entry);
            if (permissionError != null) {
                return buildErrorJson(permissionError);
            }

            Map<String, Object> baseParams = parseParams(paramsJson);
            PullOutcome outcome = pullAllRows(entry, baseParams, effectiveMaxRows);
            if (outcome.error() != null) {
                return buildErrorJson(outcome.error());
            }
            if (outcome.rows().isEmpty()) {
                return buildErrorJson("查询成功但没有数据行，未生成附件");
            }

            List<String> columns = resolveColumns(outcome.rows(), parseFields(fields));
            byte[] bytes = renderExcel(outcome.rows(), columns);
            ChatAttachment attachment = saveAttachment(fileName, bytes);
            return buildResultJson(attachment, columns, outcome);
        } catch (IllegalArgumentException e) {
            // 业务拒绝（参数/权限/上下文缺失）：留痕便于排查，不按系统异常打堆栈
            log.warn("exportData rejected: path={}, error={}", apiPath, e.getMessage());
            return buildErrorJson(e.getMessage());
        } catch (Exception e) {
            // FastDFS 上传等运行时异常：兜底转为友好错误，不中断对话
            log.error("Export data failed: path={}", apiPath, e);
            return buildErrorJson("数据导出失败，请稍后重试");
        }
    }

    // ==================== 接口解析与权限 ====================

    /** 按路径（+方法，默认 GET）在注册中心启用条目中查找，路径先做 /center-data 前缀归一化 */
    private ToolRegistryEntry resolveEntry(String apiPath, String httpMethod) {
        String normalized = normalizePath(apiPath);
        String method = httpMethod == null || httpMethod.isBlank() ? "GET" : httpMethod.trim().toUpperCase();
        for (ToolRegistryEntry entry : toolRegistryStore.listEnabled()) {
            if (normalized.equals(normalizePath(entry.getPath()))
                    && method.equalsIgnoreCase(entry.getHttpMethod())) {
                return entry;
            }
        }
        return null;
    }

    /** 规范化路径：去除 /center-data 前缀（RestClient baseUrl 已含），确保以 / 开头 */
    private String normalizePath(String path) {
        if (path == null || path.isBlank()) {
            return "/";
        }
        String normalized = path.trim();
        if (normalized.startsWith("/center-data")) {
            normalized = normalized.substring("/center-data".length());
        }
        return normalized.startsWith("/") ? normalized : "/" + normalized;
    }

    /**
     * 权限校验（fail-closed）：当前用户 authorities 与条目 operation_names 有交集才放行，
     * 口径与 DynamicToolService.hasPermission 一致；校验异常按无权限处理。
     *
     * @return null 表示通过，否则为错误消息
     */
    private String checkPermission(ToolRegistryEntry entry) {
        Integer userId = AuthContextHolder.getUserId();
        if (userId == null) {
            return "无法识别当前用户，导出失败";
        }
        String operationNames = entry.getOperationNames();
        if (operationNames == null || operationNames.isBlank()) {
            return "该接口未配置权限信息，禁止导出";
        }
        Set<String> authorities;
        try {
            authorities = backendOperationService.queryAuthorityNamesByUserId(userId);
        } catch (Exception e) {
            log.warn("exportData permission check failed: userId={}, path={}", userId, entry.getPath(), e);
            return "权限校验失败，请稍后重试";
        }
        for (String name : operationNames.split(",")) {
            if (authorities.contains(name.trim())) {
                return null;
            }
        }
        return "当前用户无该接口的导出权限，如需使用请向管理员申请对应接口权限";
    }

    // ==================== 分页拉取 ====================

    /** 分页协议:注册条目参数清单决定,不能假设所有列表接口都是 page_num/page_size 风格 */
    private enum PageStyle {
        /** 标准协议:page_num 从 1 起 + page_size(项目 PageInfo 规范) */
        STANDARD,
        /** 老式协议:page 从 0 起 + limit(老系统迁移接口,如 taihe/detail/list) */
        LEGACY,
        /** 无分页参数:仅单次拉取,依赖接口自身返回全量 */
        NONE
    }

    /**
     * 探测分页协议:按注册条目 param_desc 的参数名判断。
     * 事故背景(2026-10-28 session e5361308):对 taihe/detail/list 硬传 page_num/page_size
     * 被接口忽略,每页固定返回默认 40 行,工具误判"末页"只导出 40/69 行且 truncated。
     */
    private PageStyle detectPageStyle(ToolRegistryEntry entry) {
        Map<String, String> paramDesc = entry.getParamDesc();
        if (paramDesc == null || paramDesc.isEmpty()) {
            return PageStyle.NONE;
        }
        if (paramDesc.containsKey("page_num") || paramDesc.containsKey("page_size")) {
            return PageStyle.STANDARD;
        }
        if (paramDesc.containsKey("page") || paramDesc.containsKey("limit")) {
            return PageStyle.LEGACY;
        }
        return PageStyle.NONE;
    }

    /** 按协议为第 pageNo 页(0 起)写入分页参数;NONE 不写,依赖接口自身返回全量 */
    private void applyPageParams(Map<String, Object> params, PageStyle style, int pageNo) {
        if (style == PageStyle.STANDARD) {
            params.put("page_num", pageNo + 1);
            params.put("page_size", PAGE_SIZE);
        } else if (style == PageStyle.LEGACY) {
            // 老式接口页码从 0 起(如 taihe/list 的 offset = page * limit)
            params.put("page", pageNo);
            params.put("limit", PAGE_SIZE);
        }
    }

    /** 当前协议下单页满页行数;NONE 无分页语义,返回 MAX_VALUE 使"不满页判末页"恒不触发 */
    private int fullPageSize(PageStyle style) {
        return style == PageStyle.NONE ? Integer.MAX_VALUE : PAGE_SIZE;
    }

    /** 分页拉取的阶段结果：rows 为原始行，incomplete 表示因行数/时间/页数上限提前截断 */
    private record PullOutcome(List<JsonNode> rows, Integer total, boolean incomplete, String error) {
    }

    /**
     * 服务端分页拉全量：按探测出的分页协议翻页,单页行数 PAGE_SIZE;
     * 停止条件:空页、达 maxRows、rows 已达 total、时间预算或页数上限。
     * total 已知且未拉满时不以"本页不满页"判末页(接口单页上限可能低于 PAGE_SIZE);
     * 另有防死循环兜底:接口忽略分页参数时每页返回同批数据,首行与上页相同即停。
     */
    private PullOutcome pullAllRows(ToolRegistryEntry entry, Map<String, Object> baseParams, int maxRows) {
        HttpMethod method;
        try {
            method = HttpMethod.valueOf(entry.getHttpMethod().toUpperCase());
        } catch (Exception e) {
            return new PullOutcome(List.of(), null, true, "接口 HTTP 方法非法: " + entry.getHttpMethod());
        }

        PageStyle pageStyle = detectPageStyle(entry);
        List<JsonNode> rows = new ArrayList<>();
        Integer total = null;
        String previousFirstRow = null;
        long deadline = System.currentTimeMillis() + PULL_TIME_BUDGET_MS;
        for (int pageNo = 0; pageNo < MAX_PAGES; pageNo++) {
            Map<String, Object> pageParams = new LinkedHashMap<>(baseParams);
            applyPageParams(pageParams, pageStyle, pageNo);
            // 注册条目 path 可能带 /center-data 前缀（RestClient baseUrl 已含），
            // 与 DynamicApiToolCallback 同口径归一化，避免双前缀 404
            JsonNode root = fetchAsJson(method, normalizePath(entry.getPath()), pageParams);
            if (root.has("error_message")) {
                return new PullOutcome(rows, total, true, root.path("error_message").asText());
            }

            // 业务错误码：成功码兼容 0 与 200 两种封装约定，其余视为业务失败
            JsonNode codeNode = root.path("code");
            if (codeNode.isInt() && codeNode.asInt() != 0 && codeNode.asInt() != 200) {
                return new PullOutcome(rows, total, true,
                    "接口返回业务错误 code=" + codeNode.asInt() + " msg=" + root.path("msg").asText(""));
            }
            if (total == null) {
                // total 兼容两种结构：统一包装在 data 内；PageInfo 直返时在顶层
                JsonNode totalNode = root.path("data").path("total");
                if (!totalNode.isNumber()) {
                    totalNode = root.path("total");
                }
                if (totalNode.isNumber()) {
                    total = totalNode.asInt();
                }
            }

            JsonNode listNode = root.path("data").path("list");
            if (!listNode.isArray()) {
                listNode = root.path("list");
            }
            if (!listNode.isArray()) {
                return new PullOutcome(rows, total, true, "接口返回结构不含列表（data.list），无法分页导出");
            }
            if (listNode.isEmpty()) {
                break;
            }

            // 防死循环兜底:接口忽略分页参数时每页返回同批数据,首行与上页相同即停止(丢弃重复页)
            String firstRow = listNode.get(0).toString();
            if (firstRow.equals(previousFirstRow)) {
                log.warn("exportData pagination has no effect, stop at page {}: path={}, rows={}",
                    pageNo + 1, entry.getPath(), rows.size());
                break;
            }
            previousFirstRow = firstRow;
            listNode.forEach(rows::add);

            // 达到行数上限即停止
            if (rows.size() >= maxRows) {
                break;
            }
            // 末页判定:total 已知时以 total 为准(rows 未达 total 继续翻页);
            // total 未知时退回"本页不满页即末页"启发式
            if (total != null) {
                if (rows.size() >= total) {
                    break;
                }
            } else if (listNode.size() < fullPageSize(pageStyle)) {
                break;
            }
            // 时间预算用尽：返回已拉取部分（partial），避免撞 30s 工具超时整单失败
            if (System.currentTimeMillis() > deadline) {
                log.warn("exportData pull time budget exceeded: path={}, pages={}, rows={}",
                    entry.getPath(), pageNo + 1, rows.size());
                break;
            }
        }
        // 整页粒度拉取可能超出 maxRows 若干行，裁齐
        if (rows.size() > maxRows) {
            rows = new ArrayList<>(rows.subList(0, maxRows));
        }
        boolean incomplete = total != null && rows.size() < total;
        return new PullOutcome(rows, total, incomplete, null);
    }

    /** 发起单页请求并把响应解析为 JSON 节点；GET/DELETE 拍平 query，POST/PUT 走 JSON body */
    private JsonNode fetchAsJson(HttpMethod method, String path, Map<String, Object> params) {
        try {
            ToolApiResponse response = isBodyMethod(method)
                ? tdcApiClient.exchangeForTool(method, path, null,
                    params.isEmpty() ? Map.of() : params)
                : tdcApiClient.exchangeForTool(method, path, toQueryParams(params), null);
            if (response.file()) {
                return errorNode("列表接口意外返回文件流，无法分页导出");
            }
            return OBJECT_MAPPER.readTree(response.text());
        } catch (Exception e) {
            log.warn("exportData page fetch failed: path={}, error={}", path, e.getMessage());
            return errorNode("调用接口失败: " + e.getMessage());
        }
    }

    private boolean isBodyMethod(HttpMethod method) {
        return method == HttpMethod.POST || method == HttpMethod.PUT;
    }

    /** GET/DELETE 参数拍平：数组转逗号分隔（Spring List 绑定可直接解析），空值跳过 */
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
            // Map 序列化理论上不会失败（writeValueAsString 对纯 Map 不抛受检异常外的场景），
            // 防御性兜底：失败时退化为 toString，不阻断导出主流程
            try {
                return OBJECT_MAPPER.writeValueAsString(value);
            } catch (JsonProcessingException ex) {
                return String.valueOf(value);
            }
        }
        return String.valueOf(value);
    }

    private JsonNode errorNode(String message) {
        ObjectNode node = OBJECT_MAPPER.createObjectNode();
        node.put("error_message", message);
        return node;
    }

    // ==================== Excel 渲染与结果组装 ====================

    /** 列顺序：fields 白名单优先；未声明时按全行字段首次出现顺序收集（上限 50 列） */
    private List<String> resolveColumns(List<JsonNode> rows, List<String> fieldList) {
        if (fieldList != null && !fieldList.isEmpty()) {
            return fieldList;
        }
        LinkedHashMap<String, Integer> index = new LinkedHashMap<>();
        for (JsonNode row : rows) {
            if (!row.isObject()) {
                continue;
            }
            row.fieldNames().forEachRemaining(name -> {
                if (index.size() < MAX_COLUMNS) {
                    index.putIfAbsent(name, index.size());
                }
            });
        }
        return new ArrayList<>(index.keySet());
    }

    /** 单元格取值：标量按文本，缺失/Null 为空串，数组/对象转 JSON 文本 */
    private String cellText(JsonNode row, String column) {
        JsonNode value = row.path(column);
        if (value.isMissingNode() || value.isNull()) {
            return "";
        }
        return value.isValueNode() ? value.asText() : value.toString();
    }

    private byte[] renderExcel(List<JsonNode> rows, List<String> columns) throws IOException {
        List<List<String>> excelRows = new ArrayList<>(rows.size());
        for (JsonNode row : rows) {
            List<String> excelRow = new ArrayList<>(columns.size());
            for (String column : columns) {
                excelRow.add(cellText(row, column));
            }
            excelRows.add(excelRow);
        }
        return renderService.renderXlsx(List.of(new ExcelSheetData("数据", columns, excelRows)));
    }

    /** 落盘入库：从 ThreadLocal 取当前用户/会话上下文关联附件（口径对齐 DocumentTools） */
    private ChatAttachment saveAttachment(String fileName, byte[] bytes) throws IOException {
        Integer userId = AuthContextHolder.getUserId();
        if (userId == null) {
            throw new IllegalArgumentException("无法识别当前用户，导出失败");
        }
        return attachmentService.saveAttachment(fileName, "xlsx", bytes,
            ChatContextHolder.getSessionId(), ChatContextHolder.getTurnId(), userId.longValue(),
            ChatAttachmentService.SOURCE_AI_GENERATED);
    }

    /**
     * 构造结果 JSON：attachment_id/file_name/file_type/download_url 必须排最前，
     * 保证被截到 200 字符的工具摘要仍含前端文档卡片所需字段。
     */
    private String buildResultJson(ChatAttachment attachment, List<String> columns, PullOutcome outcome) {
        try {
            ObjectNode node = OBJECT_MAPPER.createObjectNode();
            node.put("attachment_id", attachment.getId());
            node.put("file_name", attachment.getFileName());
            node.put("file_type", attachment.getFileType());
            node.put("download_url", String.format(DOWNLOAD_URL_TEMPLATE, attachment.getId()));
            node.put("row_count", outcome.rows().size());
            if (outcome.total() != null) {
                node.put("data_total", outcome.total());
            }
            node.put("truncated", outcome.incomplete());

            ArrayNode cols = node.putArray("columns");
            columns.forEach(cols::add);
            ArrayNode preview = node.putArray("preview");
            for (int i = 0; i < outcome.rows().size() && i < PREVIEW_ROWS; i++) {
                ArrayNode previewRow = preview.addArray();
                for (int j = 0; j < columns.size() && j < PREVIEW_COLS; j++) {
                    previewRow.add(clipCell(cellText(outcome.rows().get(i), columns.get(j))));
                }
            }
            node.put("message", outcome.incomplete()
                ? "已生成 Excel 附件（达到行数/时间上限提前截断，文件仅含已拉取部分，可用 max_rows 调大或收窄条件）"
                : "已按服务端分页拉取全量并生成 Excel 附件");
            return OBJECT_MAPPER.writeValueAsString(node);
        } catch (Exception e) {
            log.error("Build export result json failed: {}", e.getMessage());
            return buildErrorJson("导出已完成但结果信息序列化失败，请联系管理员");
        }
    }

    /** 预览单元格裁剪到 60 字符，控制返回体积 */
    private String clipCell(String text) {
        return text.length() > PREVIEW_CELL_CHARS ? text.substring(0, PREVIEW_CELL_CHARS) + "…" : text;
    }

    // ==================== 入参解析 ====================

    /** 行数上限：默认 5000，夹在 [1, 20000] */
    private int resolveMaxRows(Integer maxRows) {
        if (maxRows == null || maxRows <= 0) {
            return DEFAULT_MAX_ROWS;
        }
        return Math.min(maxRows, HARD_MAX_ROWS);
    }

    /** 解析查询参数 JSON 对象；同时剥离模型误传的 page_num/page_size/fields（分页由本工具控制） */
    private Map<String, Object> parseParams(String paramsJson) {
        if (paramsJson == null || paramsJson.isBlank()) {
            return new LinkedHashMap<>();
        }
        JsonNode node;
        try {
            node = OBJECT_MAPPER.readTree(paramsJson);
        } catch (Exception e) {
            throw new IllegalArgumentException("params 必须是合法 JSON 对象字符串");
        }
        if (!node.isObject()) {
            throw new IllegalArgumentException("params 必须是 JSON 对象");
        }
        Map<String, Object> params = OBJECT_MAPPER.convertValue(node, LinkedHashMap.class);
        // 分页参数由本工具统一控制(协议探测后自动写入),模型误传时剥离,避免分页口径错乱
        params.remove("page_num");
        params.remove("page_size");
        params.remove("page");
        params.remove("limit");
        params.remove("fields");
        return params;
    }

    /** 解析字段白名单：JSON 数组或逗号分隔字符串，空声明返回 null 表示导出全部字段 */
    private List<String> parseFields(String fields) {
        if (fields == null || fields.isBlank()) {
            return null;
        }
        List<String> result = new ArrayList<>();
        try {
            JsonNode node = OBJECT_MAPPER.readTree(fields);
            if (node.isArray()) {
                node.forEach(item -> {
                    String name = item.asText(null);
                    if (name != null && !name.isBlank()) {
                        result.add(name.trim());
                    }
                });
                return result.isEmpty() ? null : result;
            }
        } catch (Exception ignored) {
            // 非 JSON 按逗号分隔字符串兜底
        }
        for (String part : fields.split(",")) {
            if (!part.isBlank()) {
                result.add(part.trim());
            }
        }
        return result.isEmpty() ? null : result;
    }

    /** 结构化错误 JSON（与 ToolCallbackEventWrapper 错误格式对齐）；统一留痕，覆盖所有错误返回点 */
    private String buildErrorJson(String message) {
        log.warn("exportData error response: {}", message);
        try {
            ObjectNode node = OBJECT_MAPPER.createObjectNode();
            node.put("error_code", "export_data_failed");
            node.put("error_message", message != null ? message : "数据导出失败");
            return OBJECT_MAPPER.writeValueAsString(node);
        } catch (Exception ignored) {
            return "{\"error_code\":\"export_data_failed\",\"error_message\":\"数据导出失败\"}";
        }
    }
}
