package com.aitdc.mcp.tool;

import java.util.HashMap;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.client.TdcApiClient;

/**
 * TDC data query tools exposed via MCP Server.
 * Each tool calls the TDC backend API via TdcApiClient,
 * forwarding auth headers for permission checking.
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Component
public class TdcTools {

    private final TdcApiClient tdcApiClient;

    public TdcTools(TdcApiClient tdcApiClient) {
        this.tdcApiClient = tdcApiClient;
    }

    /**
     * 查询音乐榜单数据。
     */
    @Tool(description = "查询音乐榜单数据，包括各类音乐排行榜信息（如热歌榜、新歌榜、飙升榜等）")
    public String queryChartData(
            @ToolParam(description = "榜单类型，如：hot（热歌榜）、new（新歌榜）、surge（飙升榜）") String chartType,
            @ToolParam(description = "查询日期，格式：YYYY-MM-DD，可选", required = false) String date) {
        Map<String, String> params = new HashMap<>();
        params.put("chart_type", chartType);
        if (date != null) {
            params.put("date", date);
        }
        return tdcApiClient.get("/backend/chart/query", params);
    }

    /**
     * 查询曲目监控数据。
     */
    @Tool(description = "查询曲目监控数据，包括版权监控、侵权追踪等信息")
    public String queryTrackMonitor(
            @ToolParam(description = "曲目名称或ISRC编码") String trackName,
            @ToolParam(description = "监控类型，如：copyright（版权）、infringement（侵权），可选", required = false) String monitorType) {
        Map<String, String> params = new HashMap<>();
        params.put("track_name", trackName);
        if (monitorType != null) {
            params.put("monitor_type", monitorType);
        }
        return tdcApiClient.get("/backend/track/monitor", params);
    }

    /**
     * 查询抖音音乐传播数据。
     */
    @Tool(description = "查询抖音（TikTok）音乐传播数据，包括使用量、播放量、传播趋势等")
    public String queryDouyinData(
            @ToolParam(description = "查询类型，如：track（单曲数据）、artist（艺人数据）、trend（趋势分析）") String queryType,
            @ToolParam(description = "时间范围，格式：YYYY-MM-DD~YYYY-MM-DD，可选", required = false) String dateRange) {
        Map<String, String> params = new HashMap<>();
        params.put("query_type", queryType);
        if (dateRange != null) {
            params.put("date_range", dateRange);
        }
        return tdcApiClient.get("/backend/douyin/query", params);
    }

    /**
     * 查询版权数据。
     */
    @Tool(description = "查询版权数据，包括歌曲版权信息、授权状态、版权方等")
    public String queryCopyrightData(
            @ToolParam(description = "查询关键词，可以是歌曲名、艺人名或ISRC编码") String keyword,
            @ToolParam(description = "查询类型，如：song（歌曲）、artist（艺人）、label（厂牌），可选", required = false) String type) {
        Map<String, String> params = new HashMap<>();
        params.put("keyword", keyword);
        if (type != null) {
            params.put("type", type);
        }
        return tdcApiClient.get("/backend/copyright/query", params);
    }
}
