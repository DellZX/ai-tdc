package com.aitdc.mcp.tool;

import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.client.TdcApiClient;
import com.aitdc.service.mcp.McpToolLogService;

/**
 * 趋势热搜工具集：对应 center-data 后端 TrendHotspotController。
 * 汇聚抖音、百度网页、百度贴吧、微博、音乐平台等多源热搜榜单数据，
 * 并提供热搜关键词的列表检索、详情趋势折线、来源下拉等能力。
 *
 * <p>对应 center-data 后端：
 * <ul>
 *   <li>/center-data/backend/trend-hotspot/douyin/hotspot</li>
 *   <li>/center-data/backend/trend-hotspot/baidu/web</li>
 *   <li>/center-data/backend/trend-hotspot/baidu/tb</li>
 *   <li>/center-data/backend/trend-hotspot/weibo/hot</li>
 *   <li>/center-data/backend/trend-hotspot/search/hot</li>
 *   <li>/center-data/backend/trend-hotspot/hotspot/source-list</li>
 *   <li>/center-data/backend/trend-hotspot/hotspot/list</li>
 *   <li>/center-data/backend/trend-hotspot/hotspot/detail</li>
 * </ul>
 *
 * @author ai-tdc
 * @date 2026-08-04
 */
@Component
public class TrendHotspotTools extends BaseTdcTools {

    public TrendHotspotTools(TdcApiClient tdcApiClient, McpToolLogService mcpToolLogService) {
        super(tdcApiClient, mcpToolLogService);
    }

    // ==================== 各平台热搜榜单 ====================

    @Tool(description = "查询抖音热点榜单。"
            + "当用户想看某天抖音上的热门话题时使用。"
            + "参数：period（日期，格式 yyyy-MM-dd，必填）、"
            + "rank_hour（榜单小时，0-23，可选，不传则取最新一小时）")
    public String getDouyinHotspot(
            @ToolParam(description = "日期，格式 yyyy-MM-dd，如 2026-08-04") String period,
            @ToolParam(description = "榜单小时（0-23），可选，不传取最新", required = false) Integer rankHour) {
        Map<String, String> params = params();
        params.put("period", period);
        putIfNotNull(params, "rank_hour", rankHour);
        return executeGet("getDouyinHotspot", "/backend/trend-hotspot/douyin/hotspot", params);
    }

    @Tool(description = "查询百度网页热点榜单。"
            + "当用户想看某天百度网页上的热搜词条时使用。"
            + "参数：period（日期，格式 yyyy-MM-dd，必填）、"
            + "rank_hour（榜单小时，0-23，可选，不传则取最新一小时）")
    public String getBaiduWebHotspot(
            @ToolParam(description = "日期，格式 yyyy-MM-dd，如 2026-08-04") String period,
            @ToolParam(description = "榜单小时（0-23），可选，不传取最新", required = false) Integer rankHour) {
        Map<String, String> params = params();
        params.put("period", period);
        putIfNotNull(params, "rank_hour", rankHour);
        return executeGet("getBaiduWebHotspot", "/backend/trend-hotspot/baidu/web", params);
    }

    @Tool(description = "查询百度贴吧热门话题榜单。"
            + "当用户想看某天百度贴吧上的热门讨论话题时使用。"
            + "参数：period（日期，格式 yyyy-MM-dd，必填）、"
            + "rank_hour（榜单小时，0-23，可选，不传则取最新一小时）")
    public String getBaiduTbHotspot(
            @ToolParam(description = "日期，格式 yyyy-MM-dd，如 2026-08-04") String period,
            @ToolParam(description = "榜单小时（0-23），可选，不传取最新", required = false) Integer rankHour) {
        Map<String, String> params = params();
        params.put("period", period);
        putIfNotNull(params, "rank_hour", rankHour);
        return executeGet("getBaiduTbHotspot", "/backend/trend-hotspot/baidu/tb", params);
    }

    @Tool(description = "查询微博热搜榜单。"
            + "当用户想看某天微博上的热搜词条时使用。"
            + "参数：period（日期，格式 yyyy-MM-dd，必填）、"
            + "rank_hour（榜单小时，0-23，可选，不传则取最新一小时）")
    public String getWeiboHot(
            @ToolParam(description = "日期，格式 yyyy-MM-dd，如 2026-08-04") String period,
            @ToolParam(description = "榜单小时（0-23），可选，不传取最新", required = false) Integer rankHour) {
        Map<String, String> params = params();
        params.put("period", period);
        putIfNotNull(params, "rank_hour", rankHour);
        return executeGet("getWeiboHot", "/backend/trend-hotspot/weibo/hot", params);
    }

    @Tool(description = "查询音乐平台热搜榜单。"
            + "当用户想看某天音乐平台上的热搜歌曲/歌手时使用。"
            + "参数：platform（音乐平台热搜内部编号，必填，1=QQ音乐 3=网易云音乐 8=酷我音乐 9=酷狗音乐；非全局渠道ID，勿与 86/112 等渠道枚举混用）、"
            + "period（日期，格式 yyyy-MM-dd，必填）、"
            + "rank_hour（榜单小时，0-23，可选，不传则取最新一小时）")
    public String getSearchHot(
            @ToolParam(description = "音乐平台热搜内部编号：1=QQ音乐、3=网易云音乐、8=酷我音乐、9=酷狗音乐。本接口使用热搜平台内部编号，非全局渠道ID，勿与 86/112 等渠道枚举混用") Integer platform,
            @ToolParam(description = "日期，格式 yyyy-MM-dd，如 2026-08-04") String period,
            @ToolParam(description = "榜单小时（0-23），可选，不传取最新", required = false) Integer rankHour) {
        Map<String, String> params = params();
        params.put("platform", String.valueOf(platform));
        params.put("period", period);
        putIfNotNull(params, "rank_hour", rankHour);
        return executeGet("getSearchHot", "/backend/trend-hotspot/search/hot", params);
    }

    // ==================== 热搜聚合查询 ====================

    @Tool(description = "获取热搜来源下拉列表。"
            + "当用户需要知道系统支持哪些热搜来源（如抖音、微博、百度等）以用于筛选时使用。无参数。")
    public String listHotspotSources() {
        return executeGet("listHotspotSources", "/backend/trend-hotspot/hotspot/source-list", null);
    }

    @Tool(description = "分页查询热搜数据列表，支持按关键词、来源、时间范围检索。"
            + "当用户想跨来源搜索某个时间段内的热搜记录时使用。"
            + "参数：keyword（搜索关键词，可选，最长100字符）、"
            + "source（热搜来源，可选，如 抖音/微博/百度网页/百度贴吧，可用 listHotspotSources 获取）、"
            + "start_date（起始日期，格式 yyyy-MM-dd，必填）、"
            + "end_date（结束日期，格式 yyyy-MM-dd，必填，半开区间不含当日）、"
            + "page_num（页码，默认1）、page_size（每页条数，默认20，最大500）")
    public String listHotspot(
            @ToolParam(description = "搜索关键词，可选，最长100字符", required = false) String keyword,
            @ToolParam(description = "热搜来源，可选，如 抖音/微博/百度网页/百度贴吧", required = false) String source,
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd，如 2026-08-01") String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd，如 2026-08-04（半开区间不含当日）") String endDate,
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认20，最大500", required = false) Integer pageSize) {
        Map<String, String> params = params();
        putIfNotNull(params, "keyword", keyword);
        putIfNotNull(params, "source", source);
        params.put("start_date", startDate);
        params.put("end_date", endDate);
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 20);
        return executeGet("listHotspot", "/backend/trend-hotspot/hotspot/list", params);
    }

    @Tool(description = "查询某条热搜词条在时间区间内的详情趋势数据点（折线图）。"
            + "当用户想看某个热搜词条随时间的排名/热度变化趋势时使用。"
            + "参数：title（热搜标题，可选）、desc（描述，可选）、"
            + "source（热搜来源，必填，如 抖音/微博/百度网页/百度贴吧）、"
            + "start_date（起始日期，格式 yyyy-MM-dd，必填）、"
            + "end_date（结束日期，格式 yyyy-MM-dd，必填，半开区间不含当日）"
            + "说明：title 与 desc 至少传一个以定位具体词条")
    public String getHotspotDetail(
            @ToolParam(description = "热搜标题，可选", required = false) String title,
            @ToolParam(description = "描述，可选", required = false) String desc,
            @ToolParam(description = "热搜来源，必填，如 抖音/微博/百度网页/百度贴吧") String source,
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd，如 2026-08-01") String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd，如 2026-08-04（半开区间不含当日）") String endDate) {
        Map<String, String> params = params();
        putIfNotNull(params, "title", title);
        putIfNotNull(params, "desc", desc);
        params.put("source", source);
        params.put("start_date", startDate);
        params.put("end_date", endDate);
        return executeGet("getHotspotDetail", "/backend/trend-hotspot/hotspot/detail", params);
    }
}
