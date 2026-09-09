package com.aitdc.mcp.tool;

import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.client.TdcApiClient;
import com.aitdc.service.mcp.McpToolLogService;

/**
 * 汽水音乐数据工具集：对应 center-data 后端 QishuiDataController。
 *
 * <p>对应 center-data 后端路径前缀：/center-data/backend/qishui-data
 * <ul>
 *   <li>/overview 总览（period 周期 1-4）</li>
 *   <li>/scale-trend 规模趋势</li>
 *   <li>/heat-trend 热度趋势</li>
 * </ul>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Component
public class QishuiTools extends BaseTdcTools {

    private static final String PATH_PREFIX = "/backend/qishui-data";

    public QishuiTools(TdcApiClient tdcApiClient, McpToolLogService mcpToolLogService) {
        super(tdcApiClient, mcpToolLogService);
    }

    @Tool(description = "获取汽水音乐数据总览（汽水热度指数、播放量、搜播指数及抖音相关指标）。"
            + "当用户想看汽水音乐整体数据概览时使用。"
            + "参数：period（统计周期，1=近1天、2=近7天、3=近30天、4=近90天，默认2）")
    public String getQishuiOverview(
            @ToolParam(description = "统计周期：1=近1天、2=近7天、3=近30天、4=近90天，默认2", required = false) Integer period) {
        Map<String, String> params = params();
        putIfNotNull(params, "period", period != null ? period : 2);
        return executeGet("getQishuiOverview", PATH_PREFIX + "/overview", params);
    }

    @Tool(description = "获取汽水音乐规模趋势（如用户量、曲库规模等指标随时间变化）。"
            + "当用户想看汽水音乐规模随时间的变化趋势时使用。"
            + "参数：start_date（开始日期 yyyy-MM-dd，可选）、end_date（结束日期 yyyy-MM-dd，可选），不传则返回默认范围")
    public String getQishuiScaleTrend(
            @ToolParam(description = "开始日期 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期 yyyy-MM-dd，可选", required = false) String endDate) {
        Map<String, String> params = params();
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        return executeGet("getQishuiScaleTrend", PATH_PREFIX + "/scale-trend", params);
    }

    @Tool(description = "获取汽水音乐热度趋势（如播放、互动等热度指标随时间变化）。"
            + "当用户想看汽水音乐热度随时间的变化趋势时使用。"
            + "参数：start_date（开始日期 yyyy-MM-dd，可选）、end_date（结束日期 yyyy-MM-dd，可选），不传则返回默认范围")
    public String getQishuiHeatTrend(
            @ToolParam(description = "开始日期 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期 yyyy-MM-dd，可选", required = false) String endDate) {
        Map<String, String> params = params();
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        return executeGet("getQishuiHeatTrend", PATH_PREFIX + "/heat-trend", params);
    }
}
