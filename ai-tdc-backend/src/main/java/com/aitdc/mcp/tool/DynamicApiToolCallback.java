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

            // 兼容两种参数格式：
            // 1. {"params": {"plat_id": 86, "track_name": "心安之地"}}  (schema 规范格式)
            // 2. {"plat_id": 86, "track_name": "心安之地"}               (AI 实际发送的扁平格式)
            JsonNode paramsNode = inputNode.path("params");
            if (!paramsNode.isObject()) {
                // 如果没有 params 包装，将整个 input 视为参数对象
                paramsNode = inputNode;
            }

            Map<String, String> params = new HashMap<>();
            if (paramsNode.isObject()) {
                paramsNode.fields().forEachRemaining(entry ->
                    params.put(entry.getKey(), entry.getValue().asText()));
            }

            String path = normalizePath(api.getPattern());

            String result;
            if (httpMethod == HttpMethod.GET) {
                result = tdcApiClient.get(path, params);
            } else {
                Object body = params.isEmpty() ? Map.of() : params;
                result = tdcApiClient.post(path, body);
            }

            return result != null ? result : "{\"error\": \"无返回数据\"}";
        } catch (Exception e) {
            throw new RuntimeException("调用接口失败: " + e.getMessage(), e);
        }
    }

    /**
     * 规范化 API 路径：去除 /center-data 前缀，因为 RestClient baseUrl 已包含。
     * 同时确保路径以 / 开头。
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
     * 生成工具描述，用清晰的业务语言说明工具用途，并包含参数提示。
     */
    private String generateDescription(BackendApi api) {
        String desc = api.getDescription();
        String pattern = api.getPattern();
        String methodName = httpMethod.name();

        StringBuilder sb = new StringBuilder();
        if (desc != null && !desc.isBlank()) {
            sb.append(desc);
        } else {
            sb.append("调用 TDC 后端接口");
        }
        sb.append("。");
        sb.append("接口路径：").append(pattern);
        sb.append("，请求方法：").append(methodName);
        sb.append("。");

        // 根据路径模式添加业务描述和参数提示
        if (pattern.contains("track-mkt-kpi")) {
            if (pattern.contains("new/query-data")) {
                sb.append("用于查询新歌营销KPI数据，通过歌曲名搜索获取 asset_id。");
                sb.append("必填参数：plat_id（平台ID）、track_name（歌曲名）。");
            } else if (pattern.contains("new/get-detail")) {
                sb.append("用于获取新歌营销KPI详情数据。");
                sb.append("必填参数：plat_id（平台ID）、asset_id（歌曲资产ID，需先调用 query-data 获取）、idx（序号，从1开始）。");
            } else if (pattern.contains("new/query-year-data")) {
                sb.append("用于查询新歌营销年度KPI数据。");
                sb.append("必填参数：plat_id（平台ID）、year（年份）。");
            } else if (pattern.contains("old/query-data")) {
                sb.append("用于查询老歌营销KPI数据，通过歌曲名搜索获取 asset_id。");
                sb.append("必填参数：plat_id（平台ID）、track_name（歌曲名）。");
            } else if (pattern.contains("old/get-detail")) {
                sb.append("用于获取老歌营销KPI详情数据。");
                sb.append("必填参数：plat_id（平台ID）、asset_id（歌曲资产ID，需先调用 query-data 获取）、idx（序号，从1开始）。");
            } else if (pattern.contains("get-by-asset-id")) {
                sb.append("通过 asset_id 获取歌曲营销数据。");
                sb.append("必填参数：asset_id。");
            } else if (pattern.contains("get-track-mkt-by-asset-id")) {
                sb.append("通过 asset_id 获取歌曲营销信息。");
                sb.append("必填参数：asset_id。");
            } else {
                sb.append("用于查询歌曲营销KPI相关数据。");
            }
        } else if (pattern.contains("dmh-track-data")) {
            if (pattern.contains("/songs-list")) {
                sb.append("用于查询歌曲数据页面的歌曲列表，支持搜索、筛选、排序和关注过滤。");
                sb.append("当用户问\"我关注的歌曲\"或\"查看关注歌曲\"时，必须调用此接口并传 followFilter=followed。");
                sb.append("参数：followFilter（关注过滤，followed=只看我关注的歌曲，other=只看未关注的，不传=全部）、");
                sb.append("keyword（搜索关键词）、searchType（搜索类型：songName/artists/albumName/tsid）、");
                sb.append("page_num（页码，默认1）、page_size（每页条数，默认20）、");
                sb.append("sortField（排序字段：dailyPlay/dailyChange/changeRate/releaseDate）、sortOrder（asc/desc）、");
                sb.append("spIdArr（渠道ID列表）、deptId（部门ID）、trackOwn（歌曲分类：1自有/2共享/0代理）、");
                sb.append("startDate/endDate（数据区间）、dailyPlayMin（播放量下限）。");
            } else if (pattern.contains("/track-detail")) {
                sb.append("用于获取歌曲详情。");
                sb.append("必填参数：tsid（歌曲ID，需先调用 /songs 搜索获取）。");
            } else if (pattern.contains("/trend")) {
                sb.append("用于查询歌曲趋势数据。");
                sb.append("必填参数：tsid（歌曲ID）。");
            } else if (pattern.contains("/platform-plays")) {
                sb.append("用于查询歌曲各平台播放数据。");
                sb.append("必填参数：tsid（歌曲ID）。");
            } else if (pattern.contains("/top-songs")) {
                sb.append("用于查询热门歌曲排行。");
                sb.append("参数：start_date、end_date、limit。");
            } else if (pattern.contains("/soaring-songs")) {
                sb.append("用于查询飙升歌曲排行。");
                sb.append("参数：start_date、end_date、limit。");
            } else if (pattern.contains("/top-artists")) {
                sb.append("用于查询热门艺人排行。");
                sb.append("参数：start_date、end_date、limit。");
            } else {
                sb.append("用于查询歌曲趋势工作台数据。");
            }
        } else if (pattern.contains("chart") || pattern.contains("statistic") || pattern.contains("report")) {
            sb.append("用于查询音乐数据统计、图表和报表。");
        } else if (pattern.contains("douyin") || pattern.contains("dy_")) {
            sb.append("用于查询抖音平台相关数据，包括热榜、传播、话题等。");
        } else if (pattern.contains("track") || pattern.contains("song")) {
            sb.append("用于查询曲目、歌曲相关信息和数据。");
        } else if (pattern.contains("copyright") || pattern.contains("infringe")) {
            sb.append("用于查询版权信息和侵权监测数据。");
        } else if (pattern.contains("dashi")) {
            sb.append("用于查询大师（达人）相关数据和榜单。");
        } else if (pattern.contains("artist") || pattern.contains("singer")) {
            sb.append("用于查询艺人、歌手相关信息。");
        } else if (pattern.contains("album")) {
            sb.append("用于查询专辑相关信息和数据。");
        } else if (pattern.contains("platform")) {
            sb.append("用于查询平台相关配置和数据。");
        } else if (pattern.contains("monitor")) {
            sb.append("用于数据监控和预警相关查询。");
        } else if (pattern.contains("rank") || pattern.contains("trend")) {
            sb.append("用于查询榜单排名和趋势数据。");
        }

        sb.append("调用时将请求参数以 JSON 格式放在 params 对象中传入。");
        return sb.toString();
    }

    /**
     * 生成通用输入 Schema。
     * GET 请求参数作为 params 对象的属性，POST 请求同理。
     * 使用 additionalProperties 允许任意键值对参数。
     */
    private String generateInputSchema(HttpMethod httpMethod) {
        ObjectNode schema = OBJECT_MAPPER.createObjectNode();
        schema.put("type", "object");
        schema.put("additionalProperties", false);

        ObjectNode properties = OBJECT_MAPPER.createObjectNode();
        ObjectNode paramsProperty = OBJECT_MAPPER.createObjectNode();
        paramsProperty.put("type", "object");
        paramsProperty.put("description", "请求参数键值对，例如：{\"plat_id\": 86, \"song_name\": \"心安之地\"}");
        paramsProperty.put("additionalProperties", true);
        properties.set("params", paramsProperty);

        schema.set("properties", properties);

        var required = OBJECT_MAPPER.createArrayNode();
        required.add("params");
        schema.set("required", required);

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
