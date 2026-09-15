package com.aitdc.mcp.tool;

import java.util.HashMap;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.client.TdcApiClient;
import com.aitdc.service.mcp.McpToolLogService;

/**
 * 榜单（Chart）相关工具集：封装 center-data 后端榜单类接口。
 *
 * <p>对应 center-data 后端 Controller：
 * <ul>
 *   <li>{@code PlatChartController} - /center-data/backend/plat-chart/*（平台榜单日/周榜详情、榜单分类与列表）</li>
 *   <li>{@code TaiheChartDetailController} - /center-data/backend/music/charts/taihe/detail/*（太合歌曲上榜汇总、列表、趋势、截图、导出）</li>
 *   <li>{@code TaiheChartDashboardController} - /center-data/backend/music/charts/taihe/dashboard/*（太合榜单 Dashboard 汇总与趋势）</li>
 * </ul>
 *
 * <p>URL 拼接规则：base-url 已含 /center-data 前缀，工具方法路径用 /backend/xxx。
 *
 * @author ai-tdc
 * @date 2026-08-04
 */
@Component
public class ChartTools extends BaseTdcTools {

    public ChartTools(TdcApiClient tdcApiClient, McpToolLogService mcpToolLogService) {
        super(tdcApiClient, mcpToolLogService);
    }

    // ==================== PlatChart 平台榜单 ====================

    @Tool(description = "查询指定平台某天某榜单的详情列表（日榜）。"
            + "当用户想看某个平台（如 QQ音乐、网易云音乐）某一天榜单上的歌曲列表时使用。"
            + "参数：plat_id（平台ID，必填，平台内部编号，枚举见 platId 参数说明）、"
            + "chart_id（榜单ID，必填）、chart_date（榜单日期，格式 yyyy-MM-dd，必填）")
    public String queryChartDetailByDaily(
            @ToolParam(description = "平台ID（必填）。本接口使用" + BaseTdcTools.PLAT_INTERNAL_ENUM) Integer platId,
            @ToolParam(description = "榜单ID") String chartId,
            @ToolParam(description = "榜单日期，格式 yyyy-MM-dd") String chartDate) {
        Map<String, String> params = params();
        params.put("plat_id", String.valueOf(platId));
        params.put("chart_id", chartId);
        params.put("chart_date", chartDate);
        return executeGet("queryChartDetailByDaily", "/backend/plat-chart/query-chart-detail-by-daily", params);
    }

    @Tool(description = "查询指定平台某周某榜单的详情列表（周榜）。"
            + "当用户想看某个平台某一周榜单上的歌曲列表时使用。"
            + "参数：plat_id（平台ID，必填，平台内部编号，勿与 86/112 等全局渠道枚举混用）、chart_id（榜单ID，必填）、"
            + "week_num（周编号，必填，格式以平台定义为准，如 2026-W31）")
    public String queryChartDetailByWeekly(
            @ToolParam(description = "平台ID。本接口使用" + BaseTdcTools.PLAT_INTERNAL_ENUM) Integer platId,
            @ToolParam(description = "榜单ID") String chartId,
            @ToolParam(description = "周编号，如 2026-W31") String weekNum) {
        Map<String, String> params = params();
        params.put("plat_id", String.valueOf(platId));
        params.put("chart_id", chartId);
        params.put("week_num", weekNum);
        return executeGet("queryChartDetailByWeekly", "/backend/plat-chart/query-chart-detail-by-weekly", params);
    }

    @Tool(description = "查询指定平台某天 QQ 专属榜单的详情列表（QQ 日榜）。"
            + "QQ 榜单字段结构与通用榜单不同（含排名变化等 QQ 专属字段），需单独接口。"
            + "参数：plat_id（平台ID，必填，平台内部编号，QQ 音乐传 1，勿与 86/112 等全局渠道枚举混用）、"
            + "chart_id（榜单ID，必填）、chart_date（榜单日期，格式 yyyy-MM-dd，必填）")
    public String queryQqChartDetailByDaily(
            @ToolParam(description = "平台ID，QQ 音乐对应内部编号 1。本接口使用" + BaseTdcTools.PLAT_INTERNAL_ENUM) Integer platId,
            @ToolParam(description = "榜单ID") String chartId,
            @ToolParam(description = "榜单日期，格式 yyyy-MM-dd") String chartDate) {
        Map<String, String> params = params();
        params.put("plat_id", String.valueOf(platId));
        params.put("chart_id", chartId);
        params.put("chart_date", chartDate);
        return executeGet("queryQqChartDetailByDaily", "/backend/plat-chart/query-qq-chart-detail-by-daily", params);
    }

    @Tool(description = "查询指定平台某周 QQ 专属榜单的详情列表（QQ 周榜）。"
            + "参数：plat_id（平台ID，必填）、chart_id（榜单ID，必填）、"
            + "week_num（周编号，必填）")
    public String queryQqChartDetailByWeekly(
            @ToolParam(description = "平台ID。本接口使用" + BaseTdcTools.PLAT_INTERNAL_ENUM) Integer platId,
            @ToolParam(description = "榜单ID") String chartId,
            @ToolParam(description = "周编号") String weekNum) {
        Map<String, String> params = params();
        params.put("plat_id", String.valueOf(platId));
        params.put("chart_id", chartId);
        params.put("week_num", weekNum);
        return executeGet("queryQqChartDetailByWeekly", "/backend/plat-chart/query-qq-chart-detail-by-weekly", params);
    }

    @Tool(description = "查询指定平台支持的榜单分类列表（如日榜/周榜/月榜等）。"
            + "当用户想了解某个平台有哪些榜单分类时使用，结果可用于后续查询具体榜单。"
            + "参数：plat_id（平台ID，必填，平台内部编号，勿与 86/112 等全局渠道枚举混用）")
    public String queryChartDistinction(
            @ToolParam(description = "平台ID。本接口使用" + BaseTdcTools.PLAT_INTERNAL_ENUM) Integer platId) {
        Map<String, String> params = params();
        params.put("plat_id", String.valueOf(platId));
        return executeGet("queryChartDistinction", "/backend/plat-chart/query-chart-distinction", params);
    }

    @Tool(description = "查询指定平台在某个榜单分类下的所有榜单列表。"
            + "当用户想知道某个平台某类（如日榜类）下有哪些具体榜单时可调用。"
            + "参数：plat_id（平台ID，必填，平台内部编号，勿与 86/112 等全局渠道枚举混用）、chart_distinction（榜单分类ID，必填，可通过 queryChartDistinction 获取）")
    public String queryChart(
            @ToolParam(description = "平台ID。本接口使用" + BaseTdcTools.PLAT_INTERNAL_ENUM) Integer platId,
            @ToolParam(description = "榜单分类ID，可通过 queryChartDistinction 获取") Integer chartDistinction) {
        Map<String, String> params = params();
        params.put("plat_id", String.valueOf(platId));
        params.put("chart_distinction", String.valueOf(chartDistinction));
        return executeGet("queryChart", "/backend/plat-chart/query-chart", params);
    }

    // ==================== TaiheChart 太合歌曲上榜详情 ====================

    @Tool(description = "查询太合歌曲上榜的汇总统计数据，包括上榜歌曲数、覆盖平台数、覆盖榜单数等。"
            + "当用户想看太合歌曲在某段时间内整体上榜表现时使用。"
            + "plat_id（平台ID，平台内部编号，默认 all 表示全部，勿与 86/112 等全局渠道枚举混用）、chart_id（榜单ID，默认 all 表示全部）、"
            + "track_own（版权归属，逗号分隔：0=代理,1=自有,2=共享，默认 1,0,2）、"
            + "track_name（歌曲名筛选，可选）、start（开始日期 yyyy-MM-dd，必填）、end（结束日期 yyyy-MM-dd，必填）")
    public String queryTaiheChartSummary(
            @ToolParam(description = "平台ID，all 表示全部平台。本接口使用平台内部编号（如 1=QQ音乐、3=网易云音乐、7=抖音、8=酷我音乐、9=酷狗音乐），非全局渠道ID，勿与 86/112 等渠道枚举混用", required = false) String platId,
            @ToolParam(description = "榜单ID，all 表示全部榜单", required = false) String chartId,
            @ToolParam(description = "版权归属，逗号分隔：0=代理,1=自有,2=共享，默认 1,0,2", required = false) String trackOwn,
            @ToolParam(description = "歌曲名筛选关键词，可选", required = false) String trackName,
            @ToolParam(description = "开始日期，格式 yyyy-MM-dd") String start,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd") String end) {
        Map<String, String> params = params();
        putIfNotNull(params, "plat_id", platId != null ? platId : "all");
        putIfNotNull(params, "chart_id", chartId != null ? chartId : "all");
        putIfNotNull(params, "track_own", trackOwn != null ? trackOwn : "1,0,2");
        putIfNotNull(params, "track_name", trackName);
        params.put("start", start);
        params.put("end", end);
        return executeGet("queryTaiheChartSummary", "/backend/music/charts/taihe/detail/summary", params);
    }

    @Tool(description = "查询太合歌曲上榜的歌曲列表，支持分页和版权归属筛选。"
            + "当用户想看太合歌曲在某段时间内具体上了哪些榜、每首歌的上榜详情时使用。"
            + "参数：plat_id（平台ID，平台内部编号，默认 all，勿与 86/112 等全局渠道枚举混用）、chart_id（榜单ID，默认 all）、"
            + "track_own（版权归属，逗号分隔，默认 1,0,2）、track_name（歌曲名筛选，可选）、"
            + "start（开始日期，必填）、end（结束日期，必填）、"
            + "limit（每页条数，默认 40）、page（页码，从 0 开始，默认 0）")
    public String queryTaiheChartTrackList(
            @ToolParam(description = "平台ID，all 表示全部。本接口使用" + BaseTdcTools.PLAT_INTERNAL_ENUM, required = false) String platId,
            @ToolParam(description = "榜单ID，all 表示全部", required = false) String chartId,
            @ToolParam(description = "版权归属，逗号分隔：0=代理,1=自有,2=共享，默认 1,0,2", required = false) String trackOwn,
            @ToolParam(description = "歌曲名筛选关键词，可选", required = false) String trackName,
            @ToolParam(description = "开始日期，格式 yyyy-MM-dd") String start,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd") String end,
            @ToolParam(description = "每页条数，默认 40", required = false) Integer limit,
            @ToolParam(description = "页码，默认0，" + BaseTdcTools.PAGE_ZERO_BASED_NOTE, required = false) Integer page) {
        Map<String, String> params = params();
        putIfNotNull(params, "plat_id", platId != null ? platId : "all");
        putIfNotNull(params, "chart_id", chartId != null ? chartId : "all");
        putIfNotNull(params, "track_own", trackOwn != null ? trackOwn : "1,0,2");
        putIfNotNull(params, "track_name", trackName);
        params.put("start", start);
        params.put("end", end);
        putIfNotNull(params, "limit", limit != null ? limit : 40);
        putIfNotNull(params, "page", page != null ? page : 0);
        return executeGet("queryTaiheChartTrackList", "/backend/music/charts/taihe/detail/list", params);
    }

    @Tool(description = "查询单首太合歌曲在指定平台榜单上的上榜趋势数据，返回按日期排列的排名序列。"
            + "当用户想看某首歌在某榜单上排名随时间的变化趋势时使用。"
            + "参数：platform（平台ID，必填，整数，平台内部编号，勿与 86/112 等全局渠道枚举混用）、id（歌曲ID，必填）、"
            + "start（开始日期，必填）、end（结束日期，必填）、"
            + "chart_type（数据粒度：day=日榜/hour=小时榜，默认 day）、"
            + "chart（榜单ID，默认 all 表示该平台所有榜单）")
    public String queryTaiheChartTrackTrend(
            @ToolParam(description = "平台ID（整数）。本接口使用" + BaseTdcTools.PLAT_INTERNAL_ENUM) Integer platform,
            @ToolParam(description = "歌曲ID") String id,
            @ToolParam(description = "开始日期，格式 yyyy-MM-dd") String start,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd") String end,
            @ToolParam(description = "数据粒度：day=日榜/hour=小时榜，默认 day", required = false) String chartType,
            @ToolParam(description = "榜单ID，默认 all 表示该平台所有榜单", required = false) String chart) {
        Map<String, String> params = params();
        params.put("platform", String.valueOf(platform));
        params.put("id", id);
        params.put("start", start);
        params.put("end", end);
        putIfNotNull(params, "chart_type", chartType != null ? chartType : "day");
        putIfNotNull(params, "chart", chart != null ? chart : "all");
        return executeGet("queryTaiheChartTrackTrend", "/backend/music/charts/taihe/detail/trend", params);
    }

    @Tool(description = "获取太合歌曲在某平台某榜单某天的上榜截图。"
            + "当用户想看某首歌在某榜单上的实际截图时使用。"
            + "注意：此接口返回的是图片二进制数据，不适合在对话中直接分析，通常用于展示或下载。"
            + "参数：plat_id（平台ID，必填，平台内部编号，勿与 86/112 等全局渠道枚举混用）、third_id（歌曲第三方ID，必填）、"
            + "chart_id（榜单ID，必填）、chart_date（榜单日期 yyyy-MM-dd，必填）")
    public String queryTaiheChartScreenshot(
            @ToolParam(description = "平台ID。本接口使用" + BaseTdcTools.PLAT_INTERNAL_ENUM) Integer platId,
            @ToolParam(description = "歌曲第三方ID") String thirdId,
            @ToolParam(description = "榜单ID") String chartId,
            @ToolParam(description = "榜单日期，格式 yyyy-MM-dd") String chartDate) {
        Map<String, String> params = params();
        params.put("plat_id", String.valueOf(platId));
        params.put("third_id", thirdId);
        params.put("chart_id", chartId);
        params.put("chart_date", chartDate);
        return executeGet("queryTaiheChartScreenshot",
                "/backend/music/charts/taihe/detail/screenshot-by-point", params);
    }

    @Tool(description = "导出太合歌曲上榜数据，触发异步导出任务（生成包含 Excel 和截图的 ZIP）。"
            + "当用户想下载太合上榜数据的 Excel/截图汇总时使用，导出任务异步执行，完成后用户可在导出中心查看。"
            + "参数：plat_id（平台ID，平台内部编号，默认 all，勿与 86/112 等全局渠道枚举混用）、chart_id（榜单ID，默认 all）、"
            + "track_own（版权归属，逗号分隔，默认 1,0,2）、track_name（歌曲名筛选，可选）、"
            + "third_id（指定歌曲第三方ID，可选）、export_plat_id（导出目标平台ID，可选，平台内部编号）、"
            + "start（开始日期，必填）、end（结束日期，必填）")
    public String exportTaiheChartTrackData(
            @ToolParam(description = "平台ID，all 表示全部。本接口使用" + BaseTdcTools.PLAT_INTERNAL_ENUM, required = false) String platId,
            @ToolParam(description = "榜单ID，all 表示全部", required = false) String chartId,
            @ToolParam(description = "版权归属，逗号分隔：0=代理,1=自有,2=共享，默认 1,0,2", required = false) String trackOwn,
            @ToolParam(description = "歌曲名筛选关键词，可选", required = false) String trackName,
            @ToolParam(description = "指定歌曲第三方ID，可选", required = false) String thirdId,
            @ToolParam(description = "导出目标平台ID，可选，与 plat_id 同为" + BaseTdcTools.PLAT_INTERNAL_ENUM, required = false) Integer exportPlatId,
            @ToolParam(description = "开始日期，格式 yyyy-MM-dd") String start,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd") String end) {
        Map<String, String> params = params();
        putIfNotNull(params, "plat_id", platId != null ? platId : "all");
        putIfNotNull(params, "chart_id", chartId != null ? chartId : "all");
        putIfNotNull(params, "track_own", trackOwn != null ? trackOwn : "1,0,2");
        putIfNotNull(params, "track_name", trackName);
        putIfNotNull(params, "third_id", thirdId);
        putIfNotNull(params, "export_plat_id", exportPlatId);
        params.put("start", start);
        params.put("end", end);
        return executeGet("exportTaiheChartTrackData",
                "/backend/music/charts/taihe/detail/export-track-data", params);
    }

    // ==================== TaiheChart 太合榜单 Dashboard ====================

    @Tool(description = "查询太合榜单 Dashboard 的汇总卡片数据，返回多个汇总指标卡片。"
            + "当用户想看太合榜单整体看板概览时使用。"
            + "参数：period（统计周期：day=日/昨日、month=月/最近一月、quarter=季度、half=半年、year=全年，默认 day）")
    public String queryTaiheChartDashboardSummary(
            @ToolParam(description = "统计周期：day=日/昨日、month=月/最近一月、quarter=季度、half=半年、year=全年，默认 day", required = false) String period) {
        Map<String, String> params = params();
        putIfNotNull(params, "period", period != null ? period : "day");
        return executeGet("queryTaiheChartDashboardSummary",
                "/backend/music/charts/taihe/dashboard/summary", params);
    }

    @Tool(description = "查询太合榜单 Dashboard 的趋势数据，返回按时间轴排列的走势序列。"
            + "当用户想看太合榜单在指定平台、榜单、时间范围内的趋势变化时使用。"
            + "参数：plat_id（平台ID，平台内部编号，必填，可为 all，勿与 86/112 等全局渠道枚举混用）、chart_id（榜单ID，必填，可为 all）、"
            + "start（开始日期，必填）、end（结束日期，必填）、"
            + "xaxis_type（X 轴聚合维度，必填：day=按日/month=按月）")
    public String queryTaiheChartDashboardTrend(
            @ToolParam(description = "平台ID，可为 all 表示全部。本接口使用" + BaseTdcTools.PLAT_INTERNAL_ENUM) String platId,
            @ToolParam(description = "榜单ID，可为 all 表示全部") String chartId,
            @ToolParam(description = "开始日期，格式 yyyy-MM-dd") String start,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd") String end,
            @ToolParam(description = "X 轴聚合维度：day=按日/month=按月") String xaxisType) {
        Map<String, String> params = params();
        params.put("plat_id", platId);
        params.put("chart_id", chartId);
        params.put("start", start);
        params.put("end", end);
        params.put("xaxis_type", xaxisType);
        return executeGet("queryTaiheChartDashboardTrend",
                "/backend/music/charts/taihe/dashboard/trend", params);
    }
}
