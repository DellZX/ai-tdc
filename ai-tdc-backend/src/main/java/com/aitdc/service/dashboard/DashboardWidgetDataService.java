package com.aitdc.service.dashboard;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.aitdc.client.TdcApiClient;
import com.aitdc.dto.DashboardWidgetSaveRequest;
import com.aitdc.dto.WidgetDataRequest;
import com.aitdc.mapper.DashboardMapper;
import com.aitdc.mapper.DashboardWidgetMapper;
import com.aitdc.mcp.tool.DbQueryTools;
import com.aitdc.model.Dashboard;
import com.aitdc.model.DashboardWidget;
import com.aitdc.model.HttpMethod;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 看板卡片取数服务：SQL 型守卫执行 + API 型转发。
 *
 * <p>数据执行身份（设计方案 3.3，工程落地差异）：
 * <ul>
 *   <li>SQL 型：表可见性按<b>创建者</b>身份校验（isTableVisible 本地校验，
 *       分享场景真正实现"创建者身份"语义）；</li>
 *   <li>API 型：按<b>当前查看者</b>身份转发（TdcApiClient 转发当前请求 token，
 *       创建者 token 无法安全获得；查看者无该接口权限时卡片显示错误，不固化权限快照）。</li>
 * </ul></p>
 *
 * <p>SQL 型执行链（防注入纵深）：
 * <ol>
 *   <li>过滤器值白名单校验：键必须在 filter_schema 声明，值按声明类型校验
 *       （date/number 正则、string 单引号转义）；</li>
 *   <li>占位符替换：{param} 替换为字面量（字符串值 'xx' 转义包裹，不可能逃逸语法）；</li>
 *   <li>包装：图表类外层 LIMIT 1000；表格类 ORDER BY + LIMIT/OFFSET 分页
 *       （排序来源：用户显式 &gt; 默认排序，列名格式白名单校验）；</li>
 *   <li>guardSql 全套守卫：单条 SELECT/黑名单/库白名单/表可见性（按创建者）/长度；</li>
 *   <li>CH 只读账号执行，行数上限由包装的 LIMIT 保证。</li>
 * </ol></p>
 *
 * @author ai-tdc
 * @date 2026-10-26
 */
@Service
public class DashboardWidgetDataService {

    private static final Logger log = LoggerFactory.getLogger(DashboardWidgetDataService.class);

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    /** 图表类卡片限行：聚合结果最多 1000 个数据点（渲染需要，非数据限制） */
    private static final int CHART_MAX_ROWS = 1000;

    /** 表格类默认分页大小 */
    private static final int DEFAULT_PAGE_SIZE = 50;

    /** SQL 占位符：{param_name}，与 propose_widget 声明的 filter_schema 对齐 */
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([a-zA-Z_][a-zA-Z0-9_]*)\\}");

    /** date 类型值格式：yyyy-MM-dd（date_range 双占位已由 filter_schema 拆成两个参数） */
    private static final Pattern DATE_VALUE = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");

    /** number 类型值格式：整数或小数 */
    private static final Pattern NUMBER_VALUE = Pattern.compile("^-?\\d+(\\.\\d+)?$");

    private final DashboardMapper dashboardMapper;
    private final DashboardWidgetMapper widgetMapper;
    private final DbQueryTools dbQueryTools;
    private final TdcApiClient tdcApiClient;
    private final DashboardService dashboardService;

    public DashboardWidgetDataService(DashboardMapper dashboardMapper,
                                      DashboardWidgetMapper widgetMapper,
                                      DbQueryTools dbQueryTools,
                                      TdcApiClient tdcApiClient,
                                      DashboardService dashboardService) {
        this.dashboardMapper = dashboardMapper;
        this.widgetMapper = widgetMapper;
        this.dbQueryTools = dbQueryTools;
        this.tdcApiClient = tdcApiClient;
        this.dashboardService = dashboardService;
    }

    /**
     * 卡片取数入口。
     *
     * @param userId  当前查看者（读鉴权用；API 型转发身份）
     * @param widgetId 卡片 id
     * @param request 过滤器值 + 分页 + 排序
     */
    public Map<String, Object> fetchWidgetData(Long userId, Long widgetId, WidgetDataRequest request) {
        DashboardWidget widget = widgetMapper.selectById(widgetId);
        if (widget == null) {
            throw new IllegalStateException("卡片不存在或已删除");
        }
        // 读鉴权：owner 本人或在分享名单内（同时取到看板拿到创建者=数据执行身份）
        Dashboard dashboard = dashboardService.requireAccessible(widget.getDashboardId(), userId);

        if (DashboardWidget.SOURCE_SQL.equals(widget.getDataSourceType())) {
            return fetchSqlWidget(widget, dashboard.getOwnerUserId(), request);
        }
        return fetchApiWidget(widget, request);
    }

    /**
     * 卡片提案预览取数：AI 提案（proposeWidget）前端预览用，卡片尚未保存无 widgetId。
     *
     * <p>校验同保存校验（validateWidget，按当前提案人），执行按提案人身份，
     * 图表类采样返回（前 50 行足够预览），表格类返回第一页。</p>
     */
    public Map<String, Object> previewWidgetData(Long userId, DashboardWidgetSaveRequest saveRequest,
            WidgetDataRequest request) {
        dashboardService.validateWidget(saveRequest, userId);
        // 临时卡片对象复用 SQL 执行链（不落库）
        DashboardWidget temp = new DashboardWidget();
        temp.setDataSourceType(saveRequest.dataSourceType());
        temp.setDataDefinition(saveRequest.dataDefinition().trim());
        temp.setChartType(saveRequest.chartType());
        temp.setFilterSchema(saveRequest.filterSchema() == null ? "" : saveRequest.filterSchema());
        temp.setDefaultOrderBy(saveRequest.defaultOrderBy() == null ? "" : saveRequest.defaultOrderBy());

        WidgetDataRequest previewRequest = request == null ? new WidgetDataRequest(null, 1, 20, null, null)
                : new WidgetDataRequest(request.filters(),
                        request.pageNum() == null ? 1 : request.pageNum(),
                        request.pageSize() == null ? 20 : request.pageSize(),
                        request.sortField(), request.sortOrder());
        if (DashboardWidget.SOURCE_SQL.equals(temp.getDataSourceType())) {
            Map<String, Object> result = fetchSqlWidget(temp, userId, previewRequest);
            result.put("preview", true);
            return result;
        }
        Map<String, Object> result = fetchApiWidget(temp, previewRequest);
        result.put("preview", true);
        return result;
    }

    /**
     * 提案预执行自检：AI 提案落库前真实执行一次（filterSchema default 参数注入 + LIMIT 20 采样）。
     *
     * <p>目的：语法错误（裸中文标识符等）、列名不存在、表无权限、默认参数格式非法等
     * 执行期错误在 AI 对话环内暴露并自修——异常消息面向模型可读，AI 收到后修正重新提案，
     * 不让坏 SQL 流到前端预览（业务用户全程无感）。静态校验（validateWidget）已在调用方完成。</p>
     */
    public void precheckWidgetSql(Long userId, DashboardWidgetSaveRequest saveRequest) {
        DashboardWidget temp = new DashboardWidget();
        temp.setDataSourceType(saveRequest.dataSourceType());
        temp.setDataDefinition(saveRequest.dataDefinition().trim());
        temp.setChartType(saveRequest.chartType());
        temp.setFilterSchema(saveRequest.filterSchema() == null ? "" : saveRequest.filterSchema());

        // 预执行用 filterSchema 声明的 default 值注入（提案规范要求每个参数必须带 default；
        // SQL 有占位符但缺 default 时 injectFilterValues 会抛可读错误，反向强制补齐）
        Map<String, String> defaults = defaultFilterValues(temp.getFilterSchema());
        WidgetDataRequest request = new WidgetDataRequest(defaults, 1, 20, null, null);
        String sql = injectFilterValues(temp, request);

        // 与真实执行同口径：table 类型走 ORDER BY + 分页包装（defaultOrderBy 引用内层别名
        // 而非输出列时此处即报错，AI 收到后自修），其余类型走限行包装
        boolean isTable = "table".equals(temp.getChartType());
        String wrapped = isTable
            ? wrapTablePage(sql, resolveOrderBy(temp, request), 20, 0)
            : wrapChartLimit(sql);
        querySqlWidget(wrapped, userId);
    }

    /** filter_schema JSON 提取默认值：[{name,default}] → name→default（字符串化，供预执行注入） */
    private Map<String, String> defaultFilterValues(String filterSchema) {
        Map<String, String> defaults = new LinkedHashMap<>();
        if (filterSchema == null || filterSchema.isBlank()) {
            return defaults;
        }
        try {
            JsonNode array = OBJECT_MAPPER.readTree(filterSchema);
            if (array.isArray()) {
                for (JsonNode item : array) {
                    String name = item.path("name").asText("");
                    JsonNode def = item.path("default");
                    if (!name.isBlank() && !def.isMissingNode() && !def.isNull()) {
                        defaults.put(name, def.asText());
                    }
                }
            }
        } catch (Exception e) {
            log.warn("filter_schema default 提取失败: {}", e.getMessage());
        }
        return defaults;
    }

    // ---------------------------------------------------------------- SQL 型

    /** SQL 型卡片执行：参数注入 → 分页/限行包装 → 守卫执行 */
    private Map<String, Object> fetchSqlWidget(DashboardWidget widget, Long ownerUserId,
            WidgetDataRequest request) {
        // 1. 过滤器值白名单校验 + 占位符替换（字符串值转义包裹，无法逃逸 SQL 语法）
        String sql = injectFilterValues(widget, request);

        // 2. 按图表类型包装分页/限行（包装自带 LIMIT，guardSql 不会再包一层）
        boolean isTable = "table".equals(widget.getChartType());
        String effectiveOrderBy = resolveOrderBy(widget, request);

        Map<String, Object> result = new LinkedHashMap<>();
        if (isTable) {
            int pageNum = request.pageNum() == null ? 1 : request.pageNum();
            int pageSize = request.pageSize() == null ? DEFAULT_PAGE_SIZE : request.pageSize();
            int offset = (pageNum - 1) * pageSize;

            // count 查询与数据页查询分别包装执行（口径一致：同一注入后 SQL）
            Long total = countSqlWidget(sql, ownerUserId);
            List<Map<String, Object>> rows = querySqlWidget(
                wrapTablePage(sql, effectiveOrderBy, pageSize, offset), ownerUserId);
            result.put("total", total);
            result.put("page_num", pageNum);
            result.put("page_size", pageSize);
            result.put("rows", rows);
            result.put("columns", columnsOf(rows));
        } else {
            List<Map<String, Object>> rows = querySqlWidget(
                wrapChartLimit(sql), ownerUserId);
            result.put("rows", rows);
            result.put("columns", columnsOf(rows));
            result.put("row_count", rows.size());
        }
        result.put("chart_type", widget.getChartType());
        result.put("executed_as", ownerUserId);
        return result;
    }

    /** 过滤器占位符注入：值经类型白名单校验后替换，未声明的过滤器键直接拒绝 */
    private String injectFilterValues(DashboardWidget widget, WidgetDataRequest request) {
        String sql = widget.getDataDefinition();
        Map<String, String> filters = request.filters();
        if (filters == null || filters.isEmpty()) {
            // 无过滤器请求但 SQL 仍有占位符：剩余占位符会被 guardSql 当作普通文本执行而报错，
            // 提前给出可读错误
            Matcher leftover = PLACEHOLDER.matcher(sql);
            if (leftover.find()) {
                throw new IllegalArgumentException("SQL 含未赋值参数 {" + leftover.group(1)
                    + "}，请提供过滤器值（在卡片过滤器栏填写后刷新）");
            }
            return sql;
        }

        // filter_schema 声明清单：name → type
        Map<String, String> declared = parseFilterSchema(widget.getFilterSchema());
        for (Map.Entry<String, String> entry : filters.entrySet()) {
            String name = entry.getKey();
            String type = declared.get(name);
            if (type == null) {
                throw new IllegalArgumentException("过滤器 " + name + " 未在卡片参数声明内，禁止注入");
            }
            String literal = toSqlLiteral(type, entry.getValue(), name);
            // quoteReplacement 防值内容中的 $/\ 干扰正则替换
            sql = sql.replaceAll("\\{" + Pattern.quote(name) + "\\}",
                Matcher.quoteReplacement(literal));
        }

        // 校验所有占位符已被赋值（声明了默认值的参数由前端填充，后端不猜默认值）
        Matcher leftover = PLACEHOLDER.matcher(sql);
        if (leftover.find()) {
            throw new IllegalArgumentException("SQL 含未赋值参数 {" + leftover.group(1)
                + "}，请提供完整过滤器值");
        }
        return sql;
    }

    /** filter_schema JSON 解析：[{name,type,...}] → name→type；空/非法返回空 Map */
    private Map<String, String> parseFilterSchema(String filterSchema) {
        Map<String, String> declared = new LinkedHashMap<>();
        if (filterSchema == null || filterSchema.isBlank()) {
            return declared;
        }
        try {
            JsonNode array = OBJECT_MAPPER.readTree(filterSchema);
            if (array.isArray()) {
                for (JsonNode item : array) {
                    String name = item.path("name").asText("");
                    String type = item.path("type").asText("string");
                    if (!name.isBlank()) {
                        declared.put(name, type);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("filter_schema 解析失败，按无过滤器处理: {}", e.getMessage());
        }
        return declared;
    }

    /**
     * 过滤器值 → SQL 字面量（白名单校验核心）：
     * date/number 正则校验后直接拼接；string 单引号转义包裹，值内容无法逃逸字符串字面量。
     */
    private String toSqlLiteral(String type, String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("过滤器 " + name + " 值为空");
        }
        if ("date".equals(type)) {
            if (!DATE_VALUE.matcher(value).matches()) {
                throw new IllegalArgumentException("过滤器 " + name + " 要求日期格式 yyyy-MM-dd");
            }
            return "'" + value + "'";
        }
        if ("number".equals(type)) {
            if (!NUMBER_VALUE.matcher(value).matches()) {
                throw new IllegalArgumentException("过滤器 " + name + " 要求数字格式");
            }
            return value;
        }
        // string：单引号翻倍转义后包裹，值整体成为字符串字面量
        return "'" + value.replace("'", "''") + "'";
    }

    /** 排序解析：用户显式排序（单列格式已由 DTO 校验）> 默认排序；字段名反引号包裹，兼容中文列名 */
    private String resolveOrderBy(DashboardWidget widget, WidgetDataRequest request) {
        if (request.sortField() != null && !request.sortField().isBlank()) {
            String order = request.sortOrder() == null ? "DESC" : request.sortOrder();
            return "`" + request.sortField() + "` " + order;
        }
        String defaultOrderBy = widget.getDefaultOrderBy();
        return defaultOrderBy == null || defaultOrderBy.isBlank() ? "1" : defaultOrderBy;
    }

    /** 图表类包装：外层限行（聚合结果最多 1000 个数据点） */
    private String wrapChartLimit(String sql) {
        return "SELECT * FROM (" + sql + ") AS _w LIMIT " + CHART_MAX_ROWS;
    }

    /** 表格类包装：外层排序 + 分页（LIMIT/OFFSET 由包装统一管理，与保存时 LIMIT 禁令配套） */
    private String wrapTablePage(String sql, String orderBy, int pageSize, int offset) {
        return "SELECT * FROM (" + sql + ") AS _w ORDER BY " + orderBy
                + " LIMIT " + pageSize + " OFFSET " + offset;
    }

    /** count 查询：与数据页同一注入后 SQL，口径一致 */
    private Long countSqlWidget(String sql, Long ownerUserId) {
        List<Map<String, Object>> rows = querySqlWidget(
            "SELECT count() AS total FROM (" + sql + ") AS _w", ownerUserId);
        if (rows.isEmpty()) {
            return 0L;
        }
        Object total = rows.get(0).get("total");
        return total == null ? 0L : ((Number) total).longValue();
    }

    /** 守卫 + 执行（表可见性按 ownerUserId=创建者身份实时校验） */
    private List<Map<String, Object>> querySqlWidget(String sql, Long ownerUserId) {
        return dbQueryTools.executeWidgetQuery(sql, ownerUserId == null ? null : ownerUserId.intValue());
    }

    /** 首行 keySet 作为列清单（LinkedHashMap 保序；空结果返回空列表） */
    private List<String> columnsOf(List<Map<String, Object>> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        return new ArrayList<>(rows.get(0).keySet());
    }

    // ---------------------------------------------------------------- API 型

    /**
     * API 型卡片执行：解析 dataDefinition（{path, method, params}）→ 合并过滤器值
     * → 按当前查看者身份转发（TdcApiClient 转发当前请求 auth header）。
     */
    private Map<String, Object> fetchApiWidget(DashboardWidget widget, WidgetDataRequest request) {
        JsonNode definition;
        try {
            definition = OBJECT_MAPPER.readTree(widget.getDataDefinition());
        } catch (Exception e) {
            throw new IllegalStateException("卡片数据定义损坏（非法 JSON），请删除后重新搭建");
        }
        String path = definition.path("path").asText("");
        String method = definition.path("method").asText("GET").toUpperCase();
        if (path.isBlank()) {
            throw new IllegalStateException("卡片数据定义缺少 path，请删除后重新搭建");
        }

        // 合并过滤器值到固化参数：声明过的键允许覆盖，未声明的键拒绝（防参数走私）
        Map<String, Object> params = new LinkedHashMap<>();
        JsonNode fixedParams = definition.path("params");
        if (fixedParams.isObject()) {
            fixedParams.fields().forEachRemaining(entry ->
                params.put(entry.getKey(), toPlainValue(entry.getValue())));
        }
        Map<String, String> declared = parseFilterSchema(widget.getFilterSchema());
        if (request.filters() != null) {
            for (Map.Entry<String, String> entry : request.filters().entrySet()) {
                if (!declared.containsKey(entry.getKey())) {
                    throw new IllegalArgumentException("过滤器 " + entry.getKey()
                        + " 未在卡片参数声明内，禁止注入");
                }
                params.put(entry.getKey(), entry.getValue());
            }
        }

        // 按注册方法转发：GET/DELETE query 拍平，POST/PUT JSON body
        HttpMethod httpMethod = HttpMethod.valueOf(method);
        String result;
        if (httpMethod == HttpMethod.GET || httpMethod == HttpMethod.DELETE) {
            Map<String, String> query = new LinkedHashMap<>();
            params.forEach((key, value) -> {
                if (value != null && !String.valueOf(value).isEmpty()) {
                    query.put(key, String.valueOf(value));
                }
            });
            result = tdcApiClient.exchangeForTool(httpMethod, path, query, null).text();
        } else {
            result = tdcApiClient.exchangeForTool(httpMethod, path, null,
                params.isEmpty() ? Map.of() : params).text();
        }

        Map<String, Object> resultNode = new LinkedHashMap<>();
        resultNode.put("raw", result == null ? "" : result);
        resultNode.put("chart_type", widget.getChartType());
        resultNode.put("executed_as", "viewer");
        return resultNode;
    }

    /** JSON 节点转普通 Java 值（标量直取，数组/对象保留结构） */
    private Object toPlainValue(JsonNode node) {
        if (node.isValueNode()) {
            if (node.isNumber()) {
                return node.numberValue();
            }
            return node.asText();
        }
        return OBJECT_MAPPER.convertValue(node, Object.class);
    }
}
