package com.aitdc.mcp.tool;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.client.TdcApiClient;
import com.aitdc.service.mcp.McpToolLogService;

/**
 * 歌曲数据工作台工具集。
 * 对应 center-data 后端 /center-data/backend/dmh-track-data/* 系列接口。
 * base-url 已含 /center-data 前缀（见 application-local.yml），
 * 工具方法路径用 /backend/dmh-track-data/xxx 即可。
 * 参数名统一 snake_case，与 center-data Controller @RequestParam(name=...) 完全一致。
 *
 * @author ai-tdc
 * @date 2026-08-03
 */
@Component
public class DmhTrackDataTools {

    private static final Logger log = LoggerFactory.getLogger(DmhTrackDataTools.class);

    private final TdcApiClient tdcApiClient;
    private final McpToolLogService mcpToolLogService;

    public DmhTrackDataTools(TdcApiClient tdcApiClient, McpToolLogService mcpToolLogService) {
        this.tdcApiClient = tdcApiClient;
        this.mcpToolLogService = mcpToolLogService;
    }

    // ==================== 工作台 ====================

    @Tool(description = "查询歌曲数据工作台的日期元数据，返回可用数据日期范围等信息。无需传入任何参数。")
    public String getWorkbenchDateMeta() {
        return executeWithLog("getWorkbenchDateMeta", "", () ->
                tdcApiClient.get("/backend/dmh-track-data/workbench-date-meta"));
    }

    @Tool(description = "查询歌曲数据工作台的汇总数据，包括总播放量、歌曲数、艺人数等概览指标。"
            + "当用户想看歌曲数据总览或工作台概况时使用。"
            + "参数：start_date（起始日期，格式yyyy-MM-dd，可选）、end_date（结束日期，格式yyyy-MM-dd，可选）、"
            + "sp_id_arr（渠道ID列表，如86。渠道枚举：86=TME,112=网易云音乐,508=汽水音乐,341=华为音乐,75=AppleMusic,98=Spotify,102=Youtube,149=抖音,132=咪咕音乐，可选）")
    public String getWorkbenchSummary(
            @ToolParam(description = "起始日期，格式：yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式：yyyy-MM-dd，可选（含当日，与开始日期构成闭区间）", required = false) String endDate,
            @ToolParam(description = "渠道ID列表，逗号分隔，如86。渠道枚举：86=TME,112=网易云音乐,508=汽水音乐,341=华为音乐,75=AppleMusic,98=Spotify,102=Youtube,149=抖音,132=咪咕音乐。可选", required = false) String spIdArr) {
        Map<String, String> params = buildDateParams(startDate, endDate, spIdArr);
        return executeWithLog("getWorkbenchSummary", params.toString(), () ->
                tdcApiClient.get("/backend/dmh-track-data/workbench-summary", params));
    }

    @Tool(description = "查询歌曲数据各渠道播放量分布统计。当用户想知道各平台（腾讯/网易云等）播放量占比时使用。"
            + "参数：start_date、end_date（日期范围，可选）、sp_id_arr（渠道ID列表，可选）")
    public String getPlatformStats(
            @ToolParam(description = "起始日期，格式：yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式：yyyy-MM-dd，可选（含当日，与开始日期构成闭区间）", required = false) String endDate,
            @ToolParam(description = "渠道ID列表，逗号分隔，可选。渠道枚举：86=TME,112=网易云音乐,508=汽水音乐,341=华为音乐,75=AppleMusic,98=Spotify,102=Youtube,149=抖音,132=咪咕音乐", required = false) String spIdArr) {
        Map<String, String> params = buildDateParams(startDate, endDate, spIdArr);
        return executeWithLog("getPlatformStats", params.toString(), () ->
                tdcApiClient.get("/backend/dmh-track-data/platform-stats", params));
    }

    @Tool(description = "查询播放量最高的头部歌曲排行榜。当用户想知道哪些歌曲播放量最高、最热门时使用。"
            + "参数：start_date、end_date（日期范围，可选）、sp_id_arr（渠道，可选）、limit（返回条数，默认10）")
    public String getTopSongs(
            @ToolParam(description = "起始日期，格式：yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式：yyyy-MM-dd，可选（含当日，与开始日期构成闭区间）", required = false) String endDate,
            @ToolParam(description = "渠道ID列表，逗号分隔，可选。渠道枚举：86=TME,112=网易云音乐,508=汽水音乐,341=华为音乐,75=AppleMusic,98=Spotify,102=Youtube,149=抖音,132=咪咕音乐", required = false) String spIdArr,
            @ToolParam(description = "返回条数，默认10", required = false) Integer limit) {
        Map<String, String> params = buildDateParams(startDate, endDate, spIdArr);
        if (limit != null) {
            params.put("limit", String.valueOf(limit));
        }
        return executeWithLog("getTopSongs", params.toString(), () ->
                tdcApiClient.get("/backend/dmh-track-data/top-songs", params));
    }

    @Tool(description = "查询播放量飙升最快的歌曲列表。当用户想知道哪些歌曲近期增长最快、正在爆发时使用。"
            + "参数：start_date、end_date（日期范围，可选）、sp_id_arr（渠道，可选）、"
            + "metric（指标类型：1=日播变化量/2=日播变化率/3=周期变化率，可选）、limit（返回条数，默认10）、change_rate_threshold（变化率阈值，可选）")
    public String getSoaringSongs(
            @ToolParam(description = "起始日期，格式：yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式：yyyy-MM-dd，可选（含当日，与开始日期构成闭区间）", required = false) String endDate,
            @ToolParam(description = "渠道ID列表，逗号分隔，可选。渠道枚举：86=TME,112=网易云音乐,508=汽水音乐,341=华为音乐,75=AppleMusic,98=Spotify,102=Youtube,149=抖音,132=咪咕音乐", required = false) String spIdArr,
            @ToolParam(description = "指标类型：1=日播变化量，2=日播变化率，3=周期变化率，可选", required = false) Integer metric,
            @ToolParam(description = "返回条数，默认10", required = false) Integer limit,
            @ToolParam(description = "变化率阈值，如0.5表示50%增长，可选", required = false) Double changeRateThreshold) {
        Map<String, String> params = buildDateParams(startDate, endDate, spIdArr);
        if (metric != null) {
            params.put("metric", String.valueOf(metric));
        }
        if (limit != null) {
            params.put("limit", String.valueOf(limit));
        }
        if (changeRateThreshold != null) {
            params.put("change_rate_threshold", String.valueOf(changeRateThreshold));
        }
        return executeWithLog("getSoaringSongs", params.toString(), () ->
                tdcApiClient.get("/backend/dmh-track-data/soaring-songs", params));
    }

    @Tool(description = "查询播放量最高的头部艺人排行榜。当用户想知道哪些艺人播放量最高时使用。"
            + "参数：start_date、end_date（日期范围，可选）、sp_id_arr（渠道，可选）、limit（返回条数，默认10）")
    public String getTopArtists(
            @ToolParam(description = "起始日期，格式：yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式：yyyy-MM-dd，可选（含当日，与开始日期构成闭区间）", required = false) String endDate,
            @ToolParam(description = "渠道ID列表，逗号分隔，可选。渠道枚举：86=TME,112=网易云音乐,508=汽水音乐,341=华为音乐,75=AppleMusic,98=Spotify,102=Youtube,149=抖音,132=咪咕音乐", required = false) String spIdArr,
            @ToolParam(description = "返回条数，默认10", required = false) Integer limit) {
        Map<String, String> params = buildDateParams(startDate, endDate, spIdArr);
        if (limit != null) {
            params.put("limit", String.valueOf(limit));
        }
        return executeWithLog("getTopArtists", params.toString(), () ->
                tdcApiClient.get("/backend/dmh-track-data/top-artists", params));
    }

    // ==================== 歌曲列表 ====================

    @Tool(description = "查询歌曲数据页面的歌曲列表，支持搜索、筛选、排序和关注过滤。"
            + "当用户问\"我关注的歌曲\"\"查看关注歌曲\"\"我关注了哪些歌\"时，必须调用此接口并传 follow_filter=followed。"
            + "当用户想搜索歌曲、查看歌曲列表时也使用此接口。"
            + "参数：follow_filter（关注过滤：followed=只看我关注的，other=只看未关注的，不传=全部）、"
            + "keyword（搜索关键词）、search_type（搜索类型：songName/artistName/albumName/tsid）、"
            + "page_num（页码，默认1）、page_size（每页条数，默认20）、"
            + "sort_field（排序字段：dailyPlay/dailyChange/changeRate/releaseDate）、sort_order（asc/desc）、"
            + "sp_id_arr（渠道ID列表，逗号分隔）、dept_id（部门ID）、track_own（歌曲分类：1自有/2共享/0代理）、"
            + "start_date/end_date（数据区间）、daily_play_min（播放量下限）")
    public String getSongList(
            @ToolParam(description = "关注过滤：followed=只看我关注的歌曲，other=只看未关注的，不传=全部。用户问\"我关注的歌曲\"时必须传followed", required = false) String followFilter,
            @ToolParam(description = "搜索关键词，歌曲名/艺人名/专辑名/TSID", required = false) String keyword,
            @ToolParam(description = "搜索类型：songName(按歌名)/artistName(按艺人)/albumName(按专辑)/tsid(按TSID)", required = false) String searchType,
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认20，最大200", required = false) Integer pageSize,
            @ToolParam(description = "排序字段：dailyPlay(播放量)/dailyChange(日变化)/changeRate(变化率)/releaseDate(发行日期)", required = false) String sortField,
            @ToolParam(description = "排序方向：asc(升序)/desc(降序)", required = false) String sortOrder,
            @ToolParam(description = "渠道ID列表，逗号分隔，如86,112。渠道枚举：86=TME,112=网易云音乐,508=汽水音乐,341=华为音乐,75=AppleMusic,98=Spotify,102=Youtube,149=抖音,132=咪咕音乐", required = false) String spIdArr,
            @ToolParam(description = "部门ID：1=内容拓展/2=秀动发行/3=版权演出/99=其他", required = false) Integer deptId,
            @ToolParam(description = "歌曲分类：1=自有/2=共享/0=代理", required = false) Integer trackOwn,
            @ToolParam(description = "起始日期，格式：yyyy-MM-dd", required = false) String startDate,
            @ToolParam(description = "结束日期，格式：yyyy-MM-dd（含当日，与开始日期构成闭区间）", required = false) String endDate,
            @ToolParam(description = "播放量下限，只返回播放量大于此值的歌曲", required = false) Long dailyPlayMin) {
        Map<String, String> params = new HashMap<>();
        if (followFilter != null) {
            params.put("follow_filter", followFilter);
        }
        if (keyword != null) {
            params.put("keyword", keyword);
        }
        if (searchType != null) {
            params.put("search_type", searchType);
        }
        params.put("page_num", pageNum != null ? String.valueOf(pageNum) : "1");
        params.put("page_size", pageSize != null ? String.valueOf(pageSize) : "20");
        if (sortField != null) {
            params.put("sort_field", sortField);
        }
        if (sortOrder != null) {
            params.put("sort_order", sortOrder);
        }
        if (spIdArr != null) {
            params.put("sp_id_arr", spIdArr);
        }
        if (deptId != null) {
            params.put("dept_id", String.valueOf(deptId));
        }
        if (trackOwn != null) {
            params.put("track_own", String.valueOf(trackOwn));
        }
        if (startDate != null) {
            params.put("start_date", startDate);
        }
        if (endDate != null) {
            params.put("end_date", endDate);
        }
        if (dailyPlayMin != null) {
            params.put("daily_play_min", String.valueOf(dailyPlayMin));
        }
        return executeWithLog("getSongList", params.toString(), () ->
                tdcApiClient.get("/backend/dmh-track-data/songs-list", params));
    }

    // ==================== 歌曲详情 ====================

    @Tool(description = "查询单首歌曲的详细信息，包括歌曲名、艺人、专辑、各平台播放量等。"
            + "当用户想看某首歌的详情时使用。参数：tsid（歌曲唯一标识，必填）")
    public String getTrackDetail(
            @ToolParam(description = "歌曲TSID（唯一标识），如T10063716774") String tsid) {
        Map<String, String> params = new HashMap<>();
        params.put("tsid", tsid);
        return executeWithLog("getTrackDetail", params.toString(), () ->
                tdcApiClient.get("/backend/dmh-track-data/track-detail", params));
    }

    @Tool(description = "查询单首歌曲的播放量趋势数据，返回按日期排列的播放量序列。"
            + "当用户想看某首歌的播放量趋势变化时使用。"
            + "参数：tsid（歌曲TSID，必填）、sp_id_arr（渠道，可选）、start_date/end_date（日期范围，可选）")
    public String getTrackTrend(
            @ToolParam(description = "歌曲TSID（唯一标识）") String tsid,
            @ToolParam(description = "渠道ID列表，逗号分隔，可选。渠道枚举：86=TME,112=网易云音乐,508=汽水音乐,341=华为音乐,75=AppleMusic,98=Spotify,102=Youtube,149=抖音,132=咪咕音乐", required = false) String spIdArr,
            @ToolParam(description = "起始日期，格式：yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式：yyyy-MM-dd，可选", required = false) String endDate) {
        Map<String, String> params = new HashMap<>();
        params.put("tsid", tsid);
        if (spIdArr != null) {
            params.put("sp_id_arr", spIdArr);
        }
        if (startDate != null) {
            params.put("start_date", startDate);
        }
        if (endDate != null) {
            params.put("end_date", endDate);
        }
        return executeWithLog("getTrackTrend", params.toString(), () ->
                tdcApiClient.get("/backend/dmh-track-data/trend", params));
    }

    @Tool(description = "查询单首歌曲在各渠道的播放量明细。当用户想知道某首歌在腾讯、网易云等各平台播放量时使用。"
            + "参数：tsid（歌曲TSID，必填）、data_date（指定日期，可选）、sp_id_arr（渠道，可选）、start_date/end_date（日期范围，可选）")
    public String getPlatformPlays(
            @ToolParam(description = "歌曲TSID（唯一标识）") String tsid,
            @ToolParam(description = "指定日期，格式：yyyy-MM-dd，可选", required = false) String dataDate,
            @ToolParam(description = "渠道ID列表，逗号分隔，可选。渠道枚举：86=TME,112=网易云音乐,508=汽水音乐,341=华为音乐,75=AppleMusic,98=Spotify,102=Youtube,149=抖音,132=咪咕音乐", required = false) String spIdArr,
            @ToolParam(description = "起始日期，格式：yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式：yyyy-MM-dd，可选", required = false) String endDate) {
        Map<String, String> params = new HashMap<>();
        params.put("tsid", tsid);
        if (dataDate != null) {
            params.put("data_date", dataDate);
        }
        if (spIdArr != null) {
            params.put("sp_id_arr", spIdArr);
        }
        if (startDate != null) {
            params.put("start_date", startDate);
        }
        if (endDate != null) {
            params.put("end_date", endDate);
        }
        return executeWithLog("getPlatformPlays", params.toString(), () ->
                tdcApiClient.get("/backend/dmh-track-data/platform-plays", params));
    }

    // ==================== 歌曲榜单 / 抖音使用 ====================

    @Tool(description = "查询单首歌曲在各大平台的榜单上榜记录。当用户想知道某首歌上了哪些榜、排名多少时使用。"
            + "参数：tsid（歌曲TSID，必填）、plat_id（平台ID，榜单内部编号如 1=QQ音乐/3=网易云音乐，默认all，勿与 86/112 等渠道枚举混用）、chart_id（榜单ID，默认all）、"
            + "start_date/end_date（日期范围，可选）、page_num/page_size（分页）")
    public String getSongChart(
            @ToolParam(description = "歌曲TSID（唯一标识）") String tsid,
            @ToolParam(description = "平台ID，默认all。本接口使用榜单内部编号（如 1=QQ音乐、3=网易云音乐、7=抖音、8=酷我音乐、9=酷狗音乐），非全局渠道ID，勿与 86/112 等渠道枚举混用", required = false) String platId,
            @ToolParam(description = "榜单ID，默认all", required = false) String chartId,
            @ToolParam(description = "起始日期，格式：yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式：yyyy-MM-dd，可选（含当日，与开始日期构成闭区间）", required = false) String endDate,
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认20，最大500", required = false) Integer pageSize) {
        Map<String, String> params = new HashMap<>();
        params.put("tsid", tsid);
        params.put("plat_id", platId != null ? platId : "all");
        params.put("chart_id", chartId != null ? chartId : "all");
        if (startDate != null) {
            params.put("start_date", startDate);
        }
        if (endDate != null) {
            params.put("end_date", endDate);
        }
        params.put("page_num", pageNum != null ? String.valueOf(pageNum) : "1");
        params.put("page_size", pageSize != null ? String.valueOf(pageSize) : "20");
        return executeWithLog("getSongChart", params.toString(), () ->
                tdcApiClient.get("/backend/dmh-track-data/song-chart", params));
    }

    @Tool(description = "查询单首歌曲在抖音的使用人数趋势。当用户想知道某首歌在抖音上有多少人在用、趋势如何时使用。"
            + "参数：tsid（歌曲TSID，必填）、start_date/end_date（日期范围，可选）")
    public String getSongDouyinUsage(
            @ToolParam(description = "歌曲TSID（唯一标识）") String tsid,
            @ToolParam(description = "起始日期，格式：yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式：yyyy-MM-dd，可选", required = false) String endDate) {
        Map<String, String> params = new HashMap<>();
        params.put("tsid", tsid);
        if (startDate != null) {
            params.put("start_date", startDate);
        }
        if (endDate != null) {
            params.put("end_date", endDate);
        }
        return executeWithLog("getSongDouyinUsage", params.toString(), () ->
                tdcApiClient.get("/backend/dmh-track-data/song-douyin-usage", params));
    }

    // ==================== 关注操作 ====================

    @Tool(description = "关注一首歌曲。当用户说\"关注这首歌\"\"添加关注\"时使用。参数：tsid（歌曲TSID，必填）")
    public String followTrack(
            @ToolParam(description = "歌曲TSID（唯一标识）") String tsid) {
        Map<String, String> body = new HashMap<>();
        body.put("tsid", tsid);
        return executeWithLog("followTrack", body.toString(), () ->
                tdcApiClient.post("/backend/dmh-track-data/follow", body));
    }

    @Tool(description = "取消关注一首歌曲。当用户说\"取消关注\"\"不再关注\"时使用。参数：tsid（歌曲TSID，必填）")
    public String unfollowTrack(
            @ToolParam(description = "歌曲TSID（唯一标识）") String tsid) {
        Map<String, String> body = new HashMap<>();
        body.put("tsid", tsid);
        return executeWithLog("unfollowTrack", body.toString(), () ->
                tdcApiClient.post("/backend/dmh-track-data/unfollow", body));
    }

    // ==================== 预警配置 ====================

    @Tool(description = "获取某首歌曲的预警配置。当用户想查看歌曲的播放量预警设置时使用。参数：tsid（歌曲TSID，必填）")
    public String getAlertConfig(
            @ToolParam(description = "歌曲TSID（唯一标识）") String tsid) {
        Map<String, String> params = new HashMap<>();
        params.put("tsid", tsid);
        return executeWithLog("getAlertConfig", params.toString(), () ->
                tdcApiClient.get("/backend/dmh-track-data/alert-config", params));
    }

    @Tool(description = "保存某首歌曲的预警配置。当用户想设置或修改歌曲的播放量预警时使用。"
            + "参数：tsid（歌曲TSID，必填）、daily_change_enabled（是否启用日变化预警，boolean）、daily_change_threshold（日变化阈值，整数）、"
            + "daily_change_rate_enabled（是否启用日变化率预警，boolean）、daily_change_rate_threshold（日变化率阈值，如0.5表示50%）。"
            + "注意：后端仅支持日变化相关字段，weekly 周变化字段后端未实现，传了也不生效。")
    public String saveAlertConfig(
            @ToolParam(description = "歌曲TSID（唯一标识）") String tsid,
            @ToolParam(description = "是否启用日变化预警，true/false", required = false) Boolean dailyChangeEnabled,
            @ToolParam(description = "日变化阈值（绝对值），可选", required = false) Integer dailyChangeThreshold,
            @ToolParam(description = "是否启用日变化率预警，true/false", required = false) Boolean dailyChangeRateEnabled,
            @ToolParam(description = "日变化率阈值（百分比），如0.5表示50%，可选", required = false) Double dailyChangeRateThreshold,
            @ToolParam(description = "是否启用周变化预警，true/false。注：后端未实现此字段，传了也不生效", required = false) Boolean weeklyChangeEnabled,
            @ToolParam(description = "周变化阈值（绝对值），可选。注：后端未实现此字段，传了也不生效", required = false) Integer weeklyChangeThreshold) {
        Map<String, Object> body = new HashMap<>();
        body.put("tsid", tsid);
        if (dailyChangeEnabled != null) {
            body.put("daily_change_enabled", dailyChangeEnabled);
        }
        if (dailyChangeThreshold != null) {
            body.put("daily_change_threshold", dailyChangeThreshold);
        }
        if (dailyChangeRateEnabled != null) {
            body.put("daily_change_rate_enabled", dailyChangeRateEnabled);
        }
        if (dailyChangeRateThreshold != null) {
            body.put("daily_change_rate_threshold", dailyChangeRateThreshold);
        }
        if (weeklyChangeEnabled != null) {
            body.put("weekly_change_enabled", weeklyChangeEnabled);
        }
        if (weeklyChangeThreshold != null) {
            body.put("weekly_change_threshold", weeklyChangeThreshold);
        }
        return executeWithLog("saveAlertConfig", body.toString(), () ->
                tdcApiClient.post("/backend/dmh-track-data/alert-config", body));
    }

    // ==================== 个性化配置 ====================

    @Tool(description = "获取当前用户的歌曲数据个性化配置。无需传入任何参数。")
    public String getCustomizeConfig() {
        return executeWithLog("getCustomizeConfig", "", () ->
                tdcApiClient.get("/backend/dmh-track-data/customize-config"));
    }

    @Tool(description = "保存当前用户的歌曲数据个性化配置（工作台展示偏好）。"
            + "当用户想调整工作台的汇总指标、平台筛选、热门歌曲/飙升歌曲/热门艺人板块或数字显示方式时使用。"
            + "参数：summary_metrics（汇总指标编码列表，如 [1,2,3]，可选）、"
            + "selected_platforms（展示的平台ID列表，全局渠道ID如 86/112，可选）、"
            + "top_songs_enabled/top_songs_limit/top_songs_change_rate_threshold（热门歌曲板块开关/条数/变化率阈值，可选）、"
            + "soaring_songs_enabled/soaring_songs_play_threshold（飙升歌曲板块开关/播放量阈值，可选）、"
            + "top_artists_enabled/top_artists_limit/top_artists_change_rate_threshold（热门艺人板块开关/条数/变化率阈值，可选）、"
            + "number_format（数字显示方式：0=千分位、1=万/亿简写，可选）。"
            + "建议先调用 getCustomizeConfig 获取当前配置，调整后再整体保存。")
    public String saveCustomizeConfig(
            @ToolParam(description = "汇总指标编码列表，可选，如 [1,2,3]", required = false) String summaryMetrics,
            @ToolParam(description = "展示的平台ID列表，可选，如 [86,112]。渠道枚举：86=TME,112=网易云音乐,508=汽水音乐,341=华为音乐,75=AppleMusic,98=Spotify,102=Youtube,149=抖音,132=咪咕音乐", required = false) String selectedPlatforms,
            @ToolParam(description = "热门歌曲板块开关 true/false，可选", required = false) Boolean topSongsEnabled,
            @ToolParam(description = "热门歌曲展示条数，可选", required = false) Integer topSongsLimit,
            @ToolParam(description = "热门歌曲变化率阈值，可选", required = false) Double topSongsChangeRateThreshold,
            @ToolParam(description = "飙升歌曲板块开关 true/false，可选", required = false) Boolean soaringSongsEnabled,
            @ToolParam(description = "飙升歌曲播放量阈值，可选", required = false) Long soaringSongsPlayThreshold,
            @ToolParam(description = "热门艺人板块开关 true/false，可选", required = false) Boolean topArtistsEnabled,
            @ToolParam(description = "热门艺人展示条数，可选", required = false) Integer topArtistsLimit,
            @ToolParam(description = "热门艺人变化率阈值，可选", required = false) Double topArtistsChangeRateThreshold,
            @ToolParam(description = "数字显示方式：0=千分位、1=万/亿简写，可选", required = false) Integer numberFormat) {
        // 后端 @RequestBody 反序列化为 snake_case 契约（CustomizeConfigParam 声明了 @JsonNaming）
        Map<String, Object> body = new HashMap<>();
        if (summaryMetrics != null) {
            body.put("summary_metrics", parseIntegerList(summaryMetrics));
        }
        if (selectedPlatforms != null) {
            body.put("selected_platforms", parseIntegerList(selectedPlatforms));
        }
        Map<String, Object> topSongs = new HashMap<>();
        putBodyIfNotNull(topSongs, "enabled", topSongsEnabled);
        putBodyIfNotNull(topSongs, "limit", topSongsLimit);
        putBodyIfNotNull(topSongs, "change_rate_threshold", topSongsChangeRateThreshold);
        if (!topSongs.isEmpty()) {
            body.put("top_songs", topSongs);
        }
        Map<String, Object> soaringSongs = new HashMap<>();
        putBodyIfNotNull(soaringSongs, "enabled", soaringSongsEnabled);
        putBodyIfNotNull(soaringSongs, "play_threshold", soaringSongsPlayThreshold);
        if (!soaringSongs.isEmpty()) {
            body.put("soaring_songs", soaringSongs);
        }
        Map<String, Object> topArtists = new HashMap<>();
        putBodyIfNotNull(topArtists, "enabled", topArtistsEnabled);
        putBodyIfNotNull(topArtists, "limit", topArtistsLimit);
        putBodyIfNotNull(topArtists, "change_rate_threshold", topArtistsChangeRateThreshold);
        if (!topArtists.isEmpty()) {
            body.put("top_artists", topArtists);
        }
        putBodyIfNotNull(body, "number_format", numberFormat);
        return executeWithLog("saveCustomizeConfig", body.toString(), () ->
                tdcApiClient.post("/backend/dmh-track-data/customize-config", body));
    }

    // ==================== 私有辅助方法 ====================

    /**
     * 构建日期+渠道通用查询参数（snake_case）
     */
    private Map<String, String> buildDateParams(String startDate, String endDate, String spIdArr) {
        Map<String, String> params = new HashMap<>();
        if (startDate != null) {
            params.put("start_date", startDate);
        }
        if (endDate != null) {
            params.put("end_date", endDate);
        }
        if (spIdArr != null) {
            params.put("sp_id_arr", spIdArr);
        }
        return params;
    }

    /**
     * 执行工具并记录调用日志。日志记录失败不影响工具调用结果。
     */
    private String executeWithLog(String toolName, String input, Supplier<String> action) {
        long start = System.currentTimeMillis();
        try {
            String result = action.get();
            safeLog(toolName, input, result, "success", System.currentTimeMillis() - start, null);
            return result;
        } catch (RuntimeException e) {
            safeLog(toolName, input, null, "failed", System.currentTimeMillis() - start, e.getMessage());
            throw e;
        }
    }

    private void safeLog(String toolName, String input, String output, String status,
                         long durationMs, String errorMsg) {
        try {
            mcpToolLogService.log(toolName, input, output, status, durationMs, "ChatClient", errorMsg);
        } catch (RuntimeException ignored) {
            // 日志记录失败不影响工具调用
            log.warn("tool log failed,不影响主流程", ignored);
        }
    }

    /**
     * 把大模型传入的整数序列字符串解析为 List<Integer>，供 @RequestBody 列表字段直传。
     * 兼容两种格式："1,2,3" 或 "[1,2,3]"。
     */
    private List<Integer> parseIntegerList(String raw) {
        if (raw == null) {
            return null;
        }
        String cleaned = raw.trim();
        if (cleaned.matches("\\[.*\\]")) {
            cleaned = cleaned.substring(1, cleaned.length() - 1).trim();
        }
        if (cleaned.isEmpty()) {
            return null;
        }
        List<Integer> result = new ArrayList<>();
        for (String part : cleaned.split(",")) {
            String s = part.trim();
            if (!s.isEmpty()) {
                result.add(Integer.valueOf(s));
            }
        }
        return result;
    }

    /** 向 JSON body 中放入非 null 值（null 表示不修改该配置项，由后端判断） */
    private void putBodyIfNotNull(Map<String, Object> body, String key, Object value) {
        if (value != null) {
            body.put(key, value);
        }
    }
}
