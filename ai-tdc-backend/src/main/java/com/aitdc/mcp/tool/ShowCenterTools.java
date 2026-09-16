package com.aitdc.mcp.tool;

import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.client.TdcApiClient;
import com.aitdc.service.mcp.McpToolLogService;

/**
 * 演出中心工具集：对应 center-data 后端演出中心相关接口。
 * 涵盖：演出类型/省份/大区选项、演出活动检索、演出详情与平台演出、
 * 演出艺人、想看数趋势、匹配统计、演出关联与类型维护、演唱会艺人/大区/关联统计。
 *
 * <p>对应 center-data 后端：/center-data/backend/show-center/*。
 * base-url 已含 /center-data 前缀（见 application-local.yml），
 * 工具方法路径用 /backend/show-center/xxx 即可。</p>
 *
 * <p>说明：Excel 导出接口（/activities/export、/concert-associations/export）
 * 返回二进制流，不适合作为 MCP @Tool 方法（返回 String），故未包含。</p>
 *
 * @author ai-tdc
 * @date 2026-09-17
 */
@Component
public class ShowCenterTools extends BaseTdcTools {

    public ShowCenterTools(TdcApiClient tdcApiClient, McpToolLogService mcpToolLogService) {
        super(tdcApiClient, mcpToolLogService);
    }

    // ==================== 基础选项 ====================

    @Tool(description = "【演出中心·类型选项】获取演出类型选项列表（活动列表 type_id 筛选的可选值来源）。"
            + "无参数。"
            + "返回：演出类型选项列表（id、名称、父级ID）")
    public String getShowTypes() {
        return executeGet("getShowTypes", "/backend/show-center/types", null);
    }

    @Tool(description = "【演出中心·省份选项】获取演出活动省份选项列表（活动列表 province_code 筛选的可选值来源）。"
            + "无参数。"
            + "返回：省份选项列表（id、名称）")
    public String getShowProvinces() {
        return executeGet("getShowProvinces", "/backend/show-center/provinces", null);
    }

    @Tool(description = "【演出中心·大区选项】获取演唱会统计使用的大区名称列表（演唱会大区统计 region 参数的可选值来源）。"
            + "无参数。"
            + "返回：大区名称字符串列表")
    public String getShowRegions() {
        return executeGet("getShowRegions", "/backend/show-center/regions", null);
    }

    // ==================== 演出活动检索 ====================

    @Tool(description = "【演出中心·活动检索】分页检索演出活动列表，支持名称、场地、主办方、类型、状态、地区、独家、时间等多条件筛选。"
            + "参数：page_num（页码，默认1）、page_size（每页条数，默认40，最大100）、"
            + "name（活动名称关键词，可选）、site_name（场地名称关键词，可选）、host_name（主办方名称关键词，可选）、"
            + "type_id（演出类型ID，可通过 getShowTypes 获取，可选）、"
            + "status_ids（演出状态ID列表，1-7，逗号分隔，可选）、"
            + "province_code（省份编码，可通过 getShowProvinces 获取，可选）、city_code（城市编码，可选）、"
            + "match_type（匹配类型，1-4，可选）、exclusive（独家类型，逗号分隔：contract=独家合约/site=独家场地，可选）、"
            + "time_type（时间类型：none=不限/session=按场次开演时间/sell=按开售时间，默认none，start_date/end_date 仅在其非 none 时生效）、"
            + "start_date（起始日期，yyyy-MM-dd，可选）、end_date（结束日期，yyyy-MM-dd，可选）、"
            + "sort_type（排序类型，1-4，默认1）、sort_order（排序方向，仅支持 desc，默认desc）"
            + "返回：演出活动分页列表（id、名称、类型、状态、场地、省市、主办方、演出时间、开售时间、创建时间、"
            + "海报、想看数、匹配类型、独家合约/独家场地标记、是否有场次及各平台演出列表）")
    public String searchShowActivities(
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认40，最大100", required = false) Integer pageSize,
            @ToolParam(description = "活动名称关键词，可选", required = false) String name,
            @ToolParam(description = "场地名称关键词，可选", required = false) String siteName,
            @ToolParam(description = "主办方名称关键词，可选", required = false) String hostName,
            @ToolParam(description = "演出类型ID，可通过 getShowTypes 获取，可选", required = false) Integer typeId,
            @ToolParam(description = "演出状态ID列表，1-7，逗号分隔，如 1,2，可选", required = false) String statusIds,
            @ToolParam(description = "省份编码，可通过 getShowProvinces 获取，可选", required = false) String provinceCode,
            @ToolParam(description = "城市编码，可选", required = false) String cityCode,
            @ToolParam(description = "匹配类型，1-4，可选", required = false) Integer matchType,
            @ToolParam(description = "独家类型，逗号分隔：contract=独家合约/site=独家场地，可选", required = false) String exclusive,
            @ToolParam(description = "时间类型：none=不限/session=按场次开演时间/sell=按开售时间，默认none", required = false) String timeType,
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd，可选，仅在 time_type 非 none 时生效", required = false) String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd，可选，仅在 time_type 非 none 时生效", required = false) String endDate,
            @ToolParam(description = "排序类型，1-4，默认1", required = false) Integer sortType,
            @ToolParam(description = "排序方向，仅支持 desc，默认desc", required = false) String sortOrder) {
        Map<String, String> params = params();
        putIfNotNull(params, "page_num", pageNum);
        putIfNotNull(params, "page_size", pageSize);
        putIfNotNull(params, "name", name);
        putIfNotNull(params, "site_name", siteName);
        putIfNotNull(params, "host_name", hostName);
        putIfNotNull(params, "type_id", typeId);
        putIfNotNull(params, "status_ids", statusIds);
        putIfNotNull(params, "province_code", provinceCode);
        putIfNotNull(params, "city_code", cityCode);
        putIfNotNull(params, "match_type", matchType);
        putIfNotNull(params, "exclusive", exclusive);
        putIfNotNull(params, "time_type", timeType);
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        putIfNotNull(params, "sort_type", sortType);
        putIfNotNull(params, "sort_order", sortOrder);
        return executeGet("searchShowActivities", "/backend/show-center/activities", params);
    }

    @Tool(description = "【演出中心·活动详情】查询单场演出活动详情。"
            + "参数：merge_id（演出合并ID，可选，优先使用）、id（平台演出ID，可选，与 platform_id 配合定位演出）、"
            + "platform_id（平台ID，可选，与 id 配合使用，未提供时按纯数字 id 兜底查询）"
            + "返回：演出活动详情（id、名称、类型、状态、场地、省市、主办方、演出时间、开售时间、创建时间、"
            + "海报、想看数、匹配类型、独家标记、是否有场次及各平台演出列表；merge_id/id/platform_id 至少提供一个）")
    public String getShowActivityDetail(
            @ToolParam(description = "演出合并ID，可选，优先于 id 使用", required = false) Long mergeId,
            @ToolParam(description = "平台演出ID，可选，与 platform_id 配合使用", required = false) String id,
            @ToolParam(description = "平台ID，可选，与 id 配合使用", required = false) Integer platformId) {
        Map<String, String> params = params();
        putIfNotNull(params, "merge_id", mergeId);
        putIfNotNull(params, "id", id);
        putIfNotNull(params, "platform_id", platformId);
        return executeGet("getShowActivityDetail", "/backend/show-center/detail", params);
    }

    @Tool(description = "【演出中心·平台演出列表】查询某个演出合并ID下各平台的演出列表（如秀动、大麦等同一演出的多平台副本）。"
            + "参数：merge_id（演出合并ID，必填，可从活动列表或详情获取）"
            + "返回：各平台演出列表（id、merge_id、平台ID/名称、第三方ID、名称、类型、状态、场地、省市、"
            + "主办方、演出时间、海报、平台链接、想看数）")
    public String getShowActivityPlatforms(
            @ToolParam(description = "演出合并ID") Long mergeId) {
        Map<String, String> params = params();
        params.put("merge_id", String.valueOf(mergeId));
        return executeGet("getShowActivityPlatforms", "/backend/show-center/platforms", params);
    }

    @Tool(description = "【演出中心·平台演出定位】按平台ID与第三方演出ID精确定位单个平台演出（可用于获取 merge_id）。"
            + "参数：platform_id（平台内部编号，必填，如 4=秀动、12=大麦）、third_id（平台侧第三方演出ID，必填）"
            + "返回：平台演出信息（id、merge_id、平台ID/名称、第三方ID、名称、类型、状态、场地、省市、"
            + "主办方、演出时间、海报、平台链接、想看数）")
    public String lookupShowPlatform(
            @ToolParam(description = "平台内部编号，如 4=秀动、12=大麦") Integer platformId,
            @ToolParam(description = "平台侧第三方演出ID") String thirdId) {
        Map<String, String> params = params();
        params.put("platform_id", String.valueOf(platformId));
        params.put("third_id", thirdId);
        return executeGet("lookupShowPlatform", "/backend/show-center/platform-lookup", params);
    }

    @Tool(description = "【演出中心·演出艺人】查询某个演出合并ID下的演出艺人列表。"
            + "参数：merge_id（演出合并ID，必填）"
            + "返回：演出艺人列表（id、名称、头像、类型）")
    public String getShowActivityArtists(
            @ToolParam(description = "演出合并ID") Long mergeId) {
        Map<String, String> params = params();
        params.put("merge_id", String.valueOf(mergeId));
        return executeGet("getShowActivityArtists", "/backend/show-center/artists", params);
    }

    @Tool(description = "【演出中心·想看趋势】查询某场演出的想看数历史趋势（按爬取时间采样的点序列）。"
            + "参数：activity_id（演出活动ID，必填）"
            + "返回：想看数趋势点列表（activity_id、第三方ID、爬取时间、想看数）")
    public String getShowWantTrend(
            @ToolParam(description = "演出活动ID") Long activityId) {
        Map<String, String> params = params();
        params.put("activity_id", String.valueOf(activityId));
        return executeGet("getShowWantTrend", "/backend/show-center/want-trend", params);
    }

    // ==================== 匹配统计 ====================

    @Tool(description = "【演出中心·匹配汇总】按演出类型统计各匹配类型的演出数量汇总。"
            + "参数：type_id（演出类型ID，必填，可通过 getShowTypes 获取）"
            + "返回：匹配类型数量列表（type 匹配类型、count 数量、statDate 统计日期）")
    public String getShowMatchSummary(
            @ToolParam(description = "演出类型ID，可通过 getShowTypes 获取") Integer typeId) {
        Map<String, String> params = params();
        params.put("type_id", String.valueOf(typeId));
        return executeGet("getShowMatchSummary", "/backend/show-center/match-summary", params);
    }

    @Tool(description = "【演出中心·匹配趋势】按演出类型查询各匹配类型的演出数量随日期变化的趋势。"
            + "参数：type_id（演出类型ID，必填，可通过 getShowTypes 获取）"
            + "返回：匹配类型趋势列表（type 匹配类型、count 数量、statDate 统计日期）")
    public String getShowMatchTrend(
            @ToolParam(description = "演出类型ID，可通过 getShowTypes 获取") Integer typeId) {
        Map<String, String> params = params();
        params.put("type_id", String.valueOf(typeId));
        return executeGet("getShowMatchTrend", "/backend/show-center/match-trend", params);
    }

    // ==================== 写操作 ====================

    @Tool(description = "【演出中心·关联演出】将秀动平台演出关联到演出合并组（建立多平台同一演出的合并关系）。"
            + "参数：merge_id（演出合并ID，必填，关联的目标合并组）、activity_id（演出活动ID，必填，"
            + "仅允许秀动平台的演出ID）"
            + "返回：无内容，成功即为关联完成")
    public String linkShowActivity(
            @ToolParam(description = "演出合并ID，关联的目标合并组") Long mergeId,
            @ToolParam(description = "演出活动ID，仅允许秀动平台的演出") Long activityId) {
        // Controller 用 @RequestParam 接收，参数以 query string 拼接到 path
        return executePut("linkShowActivity",
                "/backend/show-center/activity-link?merge_id=" + mergeId + "&activity_id=" + activityId,
                null);
    }

    @Tool(description = "【演出中心·修改演出类型】修改某场演出的演出类型。"
            + "参数：activity_id（演出活动ID，必填）、type_id（目标演出类型ID，必填，可通过 getShowTypes 获取）"
            + "返回：无内容，成功即为修改完成")
    public String changeShowActivityType(
            @ToolParam(description = "演出活动ID") Long activityId,
            @ToolParam(description = "目标演出类型ID，可通过 getShowTypes 获取") Integer typeId) {
        // Controller 用 @RequestParam 接收，参数以 query string 拼接到 path
        return executePut("changeShowActivityType",
                "/backend/show-center/activity-type?activity_id=" + activityId + "&type_id=" + typeId,
                null);
    }

    // ==================== 演唱会统计 ====================

    @Tool(description = "【演出中心·演唱会艺人统计】分页查询演唱会艺人汇总（指定日期范围内的演出场次统计）。"
            + "参数：start_date（起始日期，yyyy-MM-dd，可选）、end_date（结束日期，yyyy-MM-dd，可选）、"
            + "page_num（页码，默认1）、page_size（每页条数，默认40，最大100）、"
            + "sort_order（排序方向，取值 asc/desc，默认desc，按创建时间排序）"
            + "返回：演唱会艺人汇总分页列表（id、艺人名称、总演出场次）")
    public String getConcertArtistSummary(
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd，可选", required = false) String endDate,
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认40，最大100", required = false) Integer pageSize,
            @ToolParam(description = "排序方向，取值 asc/desc，默认desc", required = false) String sortOrder) {
        Map<String, String> params = params();
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        putIfNotNull(params, "page_num", pageNum);
        putIfNotNull(params, "page_size", pageSize);
        putIfNotNull(params, "sort_order", sortOrder);
        return executeGet("getConcertArtistSummary", "/backend/show-center/concert-artists", params);
    }

    @Tool(description = "【演出中心·演唱会大区统计】按大区查询演唱会的省份/城市维度分布统计（含想看数门槛过滤）。"
            + "参数：region（大区名称，必填，可通过 getShowRegions 获取）、"
            + "want_type（想看数条件：all=不限/min-20000=想看数下限2万/avg-10000=平均想看数下限1万，默认all）、"
            + "start_date（起始日期，yyyy-MM-dd，可选）、end_date（结束日期，yyyy-MM-dd，可选）、"
            + "page_num（页码，默认1）、page_size（每页条数，默认40，最大100）"
            + "返回：演唱会大区统计分页列表（id、第三方ID、标题、演出时间、开售时间、创建时间、城市、最高想看数、艺人）")
    public String getConcertRegionStats(
            @ToolParam(description = "大区名称，可通过 getShowRegions 获取") String region,
            @ToolParam(description = "想看数条件：all=不限/min-20000=想看数下限2万/avg-10000=平均想看数下限1万，默认all", required = false) String wantType,
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd，可选", required = false) String endDate,
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认40，最大100", required = false) Integer pageSize) {
        Map<String, String> params = params();
        params.put("region", region);
        putIfNotNull(params, "want_type", wantType);
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        putIfNotNull(params, "page_num", pageNum);
        putIfNotNull(params, "page_size", pageSize);
        return executeGet("getConcertRegionStats", "/backend/show-center/concert-region", params);
    }

    @Tool(description = "【演出中心·演唱会关联统计】分页查询演唱会与艺人的关联信息（可按是否已关联艺人过滤）。"
            + "参数：start_date（起始日期，yyyy-MM-dd，可选）、end_date（结束日期，yyyy-MM-dd，可选）、"
            + "page_num（页码，默认1）、page_size（每页条数，默认40，最大100）、"
            + "has_artist（是否仅看已关联艺人的演出，默认true）、"
            + "sort_order（排序方向，取值 asc/desc，默认desc，按创建时间排序）"
            + "返回：演唱会关联信息分页列表（id、第三方ID、名称、艺人ID列表、艺人名称列表、创建时间、"
            + "秀动演出ID列表、秀动艺人ID列表）")
    public String getConcertAssociations(
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd，可选", required = false) String endDate,
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认40，最大100", required = false) Integer pageSize,
            @ToolParam(description = "是否仅看已关联艺人的演出，默认true", required = false) Boolean hasArtist,
            @ToolParam(description = "排序方向，取值 asc/desc，默认desc", required = false) String sortOrder) {
        Map<String, String> params = params();
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        putIfNotNull(params, "page_num", pageNum);
        putIfNotNull(params, "page_size", pageSize);
        putIfNotNull(params, "has_artist", hasArtist);
        putIfNotNull(params, "sort_order", sortOrder);
        return executeGet("getConcertAssociations", "/backend/show-center/concert-associations", params);
    }
}
