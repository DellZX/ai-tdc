package com.aitdc.mcp.tool;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.client.TdcApiClient;
import com.aitdc.service.mcp.McpToolLogService;

/**
 * 大咖追踪（大石版权）工具集：封装 center-data 后端 DashiTrackController 接口。
 * 涵盖监控页管理、侵权页查询、链接详情、QQ 指标趋势、定期采集、导出与下拉选项等。
 *
 * <p>对应 center-data 后端路径前缀：/center-data/backend/music/dashi
 * <ul>
 *   <li>GET  /monitor/list             监控页分页列表</li>
 *   <li>POST /monitor/update-status    更新监控开关</li>
 *   <li>PUT  /monitor/update           编辑单条监控歌曲</li>
 *   <li>GET  /infringing/list          侵权页分页列表</li>
 *   <li>GET  /infringing/summary       侵权页汇总统计</li>
 *   <li>POST /infringing/update-auth-valid 更新授权有效状态</li>
 *   <li>GET  /infringing/link-detail   链接详情抽屉</li>
 *   <li>GET  /infringing/qq-metrics-trend QQ 音乐收藏/评论趋势</li>
 *   <li>PUT  /infringing/auto-collect  更新 QQ 平台定期采集开关</li>
 *   <li>POST /infringing/batch-auto-collect 批量定期采集 Top N</li>
 *   <li>GET  /infringing/export        导出侵权页 Excel（异步任务）</li>
 *   <li>GET  /infringing/record-companies 唱片公司下拉</li>
 *   <li>GET  /infringing/monitor-songs 监控歌曲下拉</li>
 *   <li>GET  /infringing/platforms     平台下拉</li>
 * </ul>
 *
 * <p>注：/monitor/import（上传 Excel）与 /monitor/import-template（下载模板）
 * 因涉及 MultipartFile 与 HttpServletResponse 文件流，不通过 @Tool 暴露。
 *
 * @author ai-tdc
 * @date 2026-08-04
 */
@Component
public class DashiTrackTools extends BaseTdcTools {

    /** 监控页/侵权页通用路径前缀，base-url 已含 /center-data */
    private static final String PATH_PREFIX = "/backend/music/dashi";

    public DashiTrackTools(TdcApiClient tdcApiClient, McpToolLogService mcpToolLogService) {
        super(tdcApiClient, mcpToolLogService);
    }

    // ==================== 监控页管理 ====================

    @Tool(description = "【监控页·歌曲维度·分页列表】查询大咖追踪（大石/大石版权）监控页分页列表（按歌曲维度）。"
            + "用于查看监控中采集到的歌曲列表、排名、关键词搜索、按监控状态过滤。"
            + "用户问\"大石监控歌曲\"\"大咖追踪监控\"\"监控采集的歌曲\"时用本工具。"
            + "参数：page_num（页码，默认1）、page_size（每页条数，默认10）、"
            + "keyword（歌曲名/歌手模糊搜索，可选）、monitor_status（监控开关，可选 true/false）。"
            + "返回：分页列表(list/total)")
    public String listMonitorTracks(
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认10，最大500", required = false) Integer pageSize,
            @ToolParam(description = "关键词，歌曲名/歌手模糊搜索，可选", required = false) String keyword,
            @ToolParam(description = "监控开关状态，可选 true/false", required = false) Boolean monitorStatus) {
        Map<String, String> params = params();
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 10);
        putIfNotNull(params, "keyword", keyword);
        putIfNotNull(params, "monitor_status", monitorStatus);
        return executeGet("listMonitorTracks", PATH_PREFIX + "/monitor/list", params);
    }

    @Tool(description = "【写入·监控开关】更新单条监控歌曲的监控开关状态。"
            + "用于在监控页开启/关闭某首歌曲的监控。"
            + "参数：id（大咖追踪记录ID，必填）、is_monitor（监控开关，必填 true=开启 false=关闭）")
    public String updateMonitorStatus(
            @ToolParam(description = "大咖追踪记录ID") Integer id,
            @ToolParam(description = "监控开关状态，true=开启监控，false=关闭监控") Boolean isMonitor) {
        Map<String, Object> body = new HashMap<>();
        body.put("id", id);
        body.put("is_monitor", isMonitor);
        return executePost("updateMonitorStatus", PATH_PREFIX + "/monitor/update-status", body);
    }

    @Tool(description = "【写入·编辑监控歌曲完整信息】编辑单条监控歌曲的完整信息（管理页行内编辑）。"
            + "按 id 更新整条记录，提交字段覆盖原值。"
            + "参数：id（必填）、song_name（歌曲名，可选）、original_singer（原唱，可选）、"
            + "lyricist（作词，可选）、composer（作曲，可选）、category（分类，可选）、"
            + "ratio（分成比例，可选）、lyric（歌词，可选）")
    public String updateMonitorTrack(
            @ToolParam(description = "大咖追踪记录ID") Integer id,
            @ToolParam(description = "歌曲名，可选", required = false) String songName,
            @ToolParam(description = "原唱歌手，可选", required = false) String originalSinger,
            @ToolParam(description = "作词，可选", required = false) String lyricist,
            @ToolParam(description = "作曲，可选", required = false) String composer,
            @ToolParam(description = "分类，可选", required = false) String category,
            @ToolParam(description = "分成比例，可选", required = false) String ratio,
            @ToolParam(description = "歌词，可选", required = false) String lyric) {
        Map<String, Object> body = new HashMap<>();
        body.put("id", id);
        putIfNotNullBody(body, "song_name", songName);
        putIfNotNullBody(body, "original_singer", originalSinger);
        putIfNotNullBody(body, "lyricist", lyricist);
        putIfNotNullBody(body, "composer", composer);
        putIfNotNullBody(body, "category", category);
        putIfNotNullBody(body, "ratio", ratio);
        putIfNotNullBody(body, "lyric", lyric);
        return executePut("updateMonitorTrack", PATH_PREFIX + "/monitor/update", body);
    }

    // ==================== 侵权页查询 ====================

    @Tool(description = "【侵权页·歌曲+平台聚合·分页明细列表】查询侵权页分页列表（按歌曲+平台聚合）。"
            + "用于查看盗版监控数据，支持多维度筛选：时间范围、平台、唱片公司、授权状态、链接有效性、侵权类型等。"
            + "参数：page_num（页码，默认1）、page_size（每页条数，默认10）、"
            + "query_date_start / query_date_end（查询时间范围，格式 yyyy-MM-dd HH:mm:ss，可选）、"
            + "dashi_track_ids（大咖追踪ID列表，可选）、"
            + "publish_month_start / publish_month_end（发行月份范围，可选）、"
            + "public_time（发行时间，同日精确匹配，格式 yyyy-MM-dd，可选）、"
            + "record_company（唱片公司，精确匹配，可选）、plat_id（平台ID-全局渠道ID，可选）、"
            + "auth_valid（授权有效状态，可选 true/false）、link_valid（链接有效状态，可选 true/false）、"
            + "keyword（关键词模糊搜索，可选）、monitor_song_name（监控歌曲名，精确匹配，可选）、monitor_artist（监控歌手名，精确匹配，可选）、"
            + "sort_field（排序字段：qq_comment_count/qq_favorite_count，可选）、"
            + "sort_order（排序方向：asc/desc，可选）、"
            + "hot_song_filter（热度筛选：rising=QQ音乐收藏量连续上涨，可选）、"
            + "infringement_type（侵权类型：creator=作词作曲侵权，lyric=歌词信息侵权，可选）。"
            + "返回：分页列表(list/total)")
    public String listInfringingTracks(
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认10，最大500", required = false) Integer pageSize,
            @ToolParam(description = "查询起始时间，格式 yyyy-MM-dd HH:mm:ss，可选", required = false) String queryDateStart,
            @ToolParam(description = "查询结束时间，格式 yyyy-MM-dd HH:mm:ss" + BaseTdcTools.DATE_RANGE_HALF_OPEN_NOTE + "，可选", required = false) String queryDateEnd,
            @ToolParam(description = "大咖追踪ID列表，可选", required = false) List<Integer> dashiTrackIds,
            @ToolParam(description = "发行月份起始时间，格式 yyyy-MM-dd HH:mm:ss，可选", required = false) String publishMonthStart,
            @ToolParam(description = "发行月份结束时间，格式 yyyy-MM-dd HH:mm:ss" + BaseTdcTools.DATE_RANGE_HALF_OPEN_NOTE + "，可选", required = false) String publishMonthEnd,
            @ToolParam(description = "发行时间，同日精确匹配，格式 yyyy-MM-dd，可选", required = false) String publicTime,
            @ToolParam(description = "唱片公司名称，精确匹配（需与系统内公司名完全一致），可选；可选值见 listRecordCompanies 下拉接口", required = false) String recordCompany,
            @ToolParam(description = "平台ID（全局渠道ID），可选。渠道枚举：86=TME,112=网易云音乐,508=汽水音乐,341=华为音乐,75=AppleMusic,98=Spotify,102=Youtube,149=抖音,132=咪咕音乐", required = false) Integer platId,
            @ToolParam(description = "授权有效状态，可选 true/false", required = false) Boolean authValid,
            @ToolParam(description = "链接有效状态，可选 true/false", required = false) Boolean linkValid,
            @ToolParam(description = "关键词模糊搜索，可选", required = false) String keyword,
            @ToolParam(description = "监控歌曲名（monitor_song_name），精确匹配（需与监控记录中歌曲名完全一致），可选；可选值见 listMonitorSongs 下拉接口", required = false) String monitorSongName,
            @ToolParam(description = "监控歌手名（monitor_artist），精确匹配（需与监控记录中歌手名完全一致），可选", required = false) String monitorArtist,
            @ToolParam(description = "排序字段：qq_comment_count/qq_favorite_count，可选", required = false) String sortField,
            @ToolParam(description = "排序方向：asc/desc，可选", required = false) String sortOrder,
            @ToolParam(description = "热度筛选：rising=QQ音乐收藏量连续上涨，可选", required = false) String hotSongFilter,
            @ToolParam(description = "侵权类型：creator=作词作曲侵权，lyric=歌词信息侵权，可选", required = false) String infringementType) {
        Map<String, String> params = params();
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 10);
        putIfNotNull(params, "query_date_start", queryDateStart);
        putIfNotNull(params, "query_date_end", queryDateEnd);
        putIfNotNull(params, "publish_month_start", publishMonthStart);
        putIfNotNull(params, "publish_month_end", publishMonthEnd);
        putIfNotNull(params, "public_time", publicTime);
        putIfNotNull(params, "record_company", recordCompany);
        putIfNotNull(params, "plat_id", platId);
        putIfNotNull(params, "auth_valid", authValid);
        putIfNotNull(params, "link_valid", linkValid);
        putIfNotNull(params, "keyword", keyword);
        putIfNotNull(params, "monitor_song_name", monitorSongName);
        putIfNotNull(params, "monitor_artist", monitorArtist);
        putIfNotNull(params, "sort_field", sortField);
        putIfNotNull(params, "sort_order", sortOrder);
        putIfNotNull(params, "hot_song_filter", hotSongFilter);
        putIfNotNull(params, "infringement_type", infringementType);
        // 数组参数：序列化为重复 key
        if (dashiTrackIds != null && !dashiTrackIds.isEmpty()) {
            params.put("dashi_track_ids", joinIds(dashiTrackIds));
        }
        return executeGet("listInfringingTracks", PATH_PREFIX + "/infringing/list", params);
    }

    @Tool(description = "【侵权页·汇总统计·返回汇总卡片】查询侵权页汇总统计卡（与列表同口径聚合）。"
            + "用于查看侵权监控的总览数据，过滤条件与 infringingList 一致（不含分页与排序）。"
            + "参数：query_date_start / query_date_end（查询时间范围，可选）、"
            + "dashi_track_ids（大咖追踪ID列表，可选）、"
            + "publish_month_start / publish_month_end（发行月份范围，可选）、"
            + "record_company（唱片公司，精确匹配，可选）、plat_id（平台ID-全局渠道ID，可选）、"
            + "auth_valid（授权有效状态，可选）、link_valid（链接有效状态，可选）、"
            + "keyword（关键词，可选）、"
            + "hot_song_filter（热度筛选，可选）、infringement_type（侵权类型，可选）。"
            + "返回：汇总统计")
    public String getInfringingSummary(
            @ToolParam(description = "查询起始时间，格式 yyyy-MM-dd HH:mm:ss，可选", required = false) String queryDateStart,
            @ToolParam(description = "查询结束时间，格式 yyyy-MM-dd HH:mm:ss" + BaseTdcTools.DATE_RANGE_HALF_OPEN_NOTE + "，可选", required = false) String queryDateEnd,
            @ToolParam(description = "大咖追踪ID列表，可选", required = false) List<Integer> dashiTrackIds,
            @ToolParam(description = "发行月份起始时间，格式 yyyy-MM-dd HH:mm:ss，可选", required = false) String publishMonthStart,
            @ToolParam(description = "发行月份结束时间，格式 yyyy-MM-dd HH:mm:ss" + BaseTdcTools.DATE_RANGE_HALF_OPEN_NOTE + "，可选", required = false) String publishMonthEnd,
            @ToolParam(description = "唱片公司名称，精确匹配（需与系统内公司名完全一致），可选；可选值见 listRecordCompanies 下拉接口", required = false) String recordCompany,
            @ToolParam(description = "平台ID（全局渠道ID），可选。渠道枚举：86=TME,112=网易云音乐,508=汽水音乐,341=华为音乐,75=AppleMusic,98=Spotify,102=Youtube,149=抖音,132=咪咕音乐", required = false) Integer platId,
            @ToolParam(description = "授权有效状态，可选 true/false", required = false) Boolean authValid,
            @ToolParam(description = "链接有效状态，可选 true/false", required = false) Boolean linkValid,
            @ToolParam(description = "关键词模糊搜索，可选", required = false) String keyword,
            @ToolParam(description = "热度筛选：rising=QQ音乐收藏量连续上涨，可选", required = false) String hotSongFilter,
            @ToolParam(description = "侵权类型：creator=作词作曲侵权，lyric=歌词信息侵权，可选", required = false) String infringementType) {
        Map<String, String> params = params();
        putIfNotNull(params, "query_date_start", queryDateStart);
        putIfNotNull(params, "query_date_end", queryDateEnd);
        putIfNotNull(params, "publish_month_start", publishMonthStart);
        putIfNotNull(params, "publish_month_end", publishMonthEnd);
        putIfNotNull(params, "record_company", recordCompany);
        putIfNotNull(params, "plat_id", platId);
        putIfNotNull(params, "auth_valid", authValid);
        putIfNotNull(params, "link_valid", linkValid);
        putIfNotNull(params, "keyword", keyword);
        putIfNotNull(params, "hot_song_filter", hotSongFilter);
        putIfNotNull(params, "infringement_type", infringementType);
        if (dashiTrackIds != null && !dashiTrackIds.isEmpty()) {
            params.put("dashi_track_ids", joinIds(dashiTrackIds));
        }
        return executeGet("getInfringingSummary", PATH_PREFIX + "/infringing/summary", params);
    }

    @Tool(description = "【写入·授权状态标记】更新授权有效状态（按分组键批量更新，人工维护字段，Runner 刷新时不覆盖）。"
            + "用于在侵权页人工标记某首歌曲在某分组的授权是否有效。"
            + "参数：dashi_track_id（必填）、monitor_song_name（监控歌曲名，精确匹配，可选）、monitor_artist（监控歌手名，精确匹配，可选）、"
            + "company_name（唱片公司，精确匹配，可选）、public_time（发行时间，可选）、"
            + "is_license_valid（授权是否有效，必填 true=有效 false=无效）")
    public String updateAuthValid(
            @ToolParam(description = "大咖追踪ID") Integer dashiTrackId,
            @ToolParam(description = "监控歌曲名（monitor_song_name），精确匹配（需与监控记录中歌曲名完全一致），可选；可选值见 listMonitorSongs 下拉接口", required = false) String monitorSongName,
            @ToolParam(description = "监控歌手名（monitor_artist），精确匹配（需与监控记录中歌手名完全一致），可选", required = false) String monitorArtist,
            @ToolParam(description = "唱片公司，可选", required = false) String companyName,
            @ToolParam(description = "发行时间，格式 yyyy-MM-dd HH:mm:ss，可选", required = false) String publicTime,
            @ToolParam(description = "授权是否有效，true=有效 false=无效") Boolean isLicenseValid) {
        Map<String, Object> body = new HashMap<>();
        body.put("dashi_track_id", dashiTrackId);
        putIfNotNullBody(body, "monitor_song_name", monitorSongName);
        putIfNotNullBody(body, "monitor_artist", monitorArtist);
        putIfNotNullBody(body, "company_name", companyName);
        putIfNotNullBody(body, "public_time", publicTime);
        body.put("is_license_valid", isLicenseValid);
        return executePost("updateAuthValid", PATH_PREFIX + "/infringing/update-auth-valid", body);
    }

    @Tool(description = "【侵权页·单曲目·链接详情抽屉】查询链接详情抽屉（按聚合键查询该盗版歌曲在四个平台的所有监控链接明细）。"
            + "用于点击侵权页某行后展开查看四平台链接详情。"
            + "参数：dashi_track_id（必填）、monitor_song_name（监控歌曲名，精确匹配，可选）、monitor_artist（监控歌手名，精确匹配，可选）、"
            + "company_name（唱片公司，精确匹配，可选）、public_time（发行时间，可选）。"
            + "返回：链接明细列表（非分页）")
    public String getLinkDetail(
            @ToolParam(description = "大咖追踪ID") Integer dashiTrackId,
            @ToolParam(description = "监控歌曲名（monitor_song_name），精确匹配（需与监控记录中歌曲名完全一致），可选；可选值见 listMonitorSongs 下拉接口", required = false) String monitorSongName,
            @ToolParam(description = "监控歌手名（monitor_artist），精确匹配（需与监控记录中歌手名完全一致），可选", required = false) String monitorArtist,
            @ToolParam(description = "唱片公司，可选", required = false) String companyName,
            @ToolParam(description = "发行时间，格式 yyyy-MM-dd HH:mm:ss，可选", required = false) String publicTime) {
        Map<String, String> params = params();
        params.put("dashi_track_id", String.valueOf(dashiTrackId));
        putIfNotNull(params, "monitor_song_name", monitorSongName);
        putIfNotNull(params, "monitor_artist", monitorArtist);
        putIfNotNull(params, "company_name", companyName);
        putIfNotNull(params, "public_time", publicTime);
        return executeGet("getLinkDetail", PATH_PREFIX + "/infringing/link-detail", params);
    }

    @Tool(description = "【侵权页·单曲目·QQ指标趋势序列】查询 QQ 音乐收藏/评论趋势数据（按时间序列）。"
            + "用于查看某首歌曲在 QQ 音乐平台的收藏量和评论数随时间变化趋势。"
            + "参数：third_id（QQ 平台第三方ID，必填）。"
            + "返回：趋势序列")
    public String getQqMetricsTrend(
            @ToolParam(description = "QQ 平台第三方ID") String thirdId) {
        Map<String, String> params = params();
        params.put("third_id", thirdId);
        return executeGet("getQqMetricsTrend", PATH_PREFIX + "/infringing/qq-metrics-trend", params);
    }

    // ==================== 定期采集 ====================

    @Tool(description = "【写入·定期采集开关】更新单首歌曲的 QQ 平台定期采集开关。"
            + "用于开启/关闭某首歌曲在 QQ 音乐的收藏量/评论数定期采集。"
            + "参数：third_id（QQ 平台第三方ID，必填）、is_monitor_stats（是否定期采集，必填 true=开启 false=关闭）")
    public String updateAutoCollect(
            @ToolParam(description = "QQ 平台第三方ID") String thirdId,
            @ToolParam(description = "是否定期采集，true=开启 false=关闭") Boolean isMonitorStats) {
        Map<String, String> params = params();
        params.put("third_id", thirdId);
        params.put("is_monitor_stats", String.valueOf(isMonitorStats));
        // 注意：此接口虽为 PUT，但参数通过 @RequestParam 走 query string
        return executePutWithQuery("updateAutoCollect", PATH_PREFIX + "/infringing/auto-collect", params);
    }

    @Tool(description = "【写入·批量定期采集Top N】批量定期采集 Top N：先清空所有 QQ 平台行的定期采集开关，"
            + "再全局按 QQ 收藏量降序排名前 top_n 的歌曲开启定期采集。"
            + "用于一次性配置高热度歌曲的定期采集任务。"
            + "参数：top_n（Top N 数量，必填，可选值 200/300/400/500）")
    public String batchAutoCollect(
            @ToolParam(description = "Top N 数量，可选值 200/300/400/500") Integer topN) {
        Map<String, Object> body = new HashMap<>();
        body.put("top_n", topN);
        return executePost("batchAutoCollect", PATH_PREFIX + "/infringing/batch-auto-collect", body);
    }

    // ==================== 导出 ====================

    @Tool(description = "【侵权页·导出·异步任务】导出侵权页 Excel（异步任务）。"
            + "查询参数与 infringingList 一致（不含分页与排序），"
            + "此接口仅创建 user_task（READY）后立即返回，实际导出由后台任务分页查询 + 分批写入完成，"
            + "完成后文件落 FastDFS，可在任务中心查看进度并下载。"
            + "参数：query_date_start / query_date_end（查询时间范围，可选）、"
            + "dashi_track_ids（大咖追踪ID列表，可选）、"
            + "publish_month_start / publish_month_end（发行月份范围，可选）、"
            + "record_company（唱片公司，精确匹配，可选）、plat_id（平台ID-全局渠道ID，可选）、"
            + "auth_valid（授权有效状态，可选）、link_valid（链接有效状态，可选）、"
            + "keyword（关键词，可选）、"
            + "hot_song_filter（热度筛选，可选）、infringement_type（侵权类型，可选）。"
            + "返回：任务创建确认（异步，非文件内容）")
    public String exportInfringing(
            @ToolParam(description = "查询起始时间，格式 yyyy-MM-dd HH:mm:ss，可选", required = false) String queryDateStart,
            @ToolParam(description = "查询结束时间，格式 yyyy-MM-dd HH:mm:ss" + BaseTdcTools.DATE_RANGE_HALF_OPEN_NOTE + "，可选", required = false) String queryDateEnd,
            @ToolParam(description = "大咖追踪ID列表，可选", required = false) List<Integer> dashiTrackIds,
            @ToolParam(description = "发行月份起始时间，格式 yyyy-MM-dd HH:mm:ss，可选", required = false) String publishMonthStart,
            @ToolParam(description = "发行月份结束时间，格式 yyyy-MM-dd HH:mm:ss" + BaseTdcTools.DATE_RANGE_HALF_OPEN_NOTE + "，可选", required = false) String publishMonthEnd,
            @ToolParam(description = "唱片公司名称，精确匹配（需与系统内公司名完全一致），可选；可选值见 listRecordCompanies 下拉接口", required = false) String recordCompany,
            @ToolParam(description = "平台ID（全局渠道ID），可选。渠道枚举：86=TME,112=网易云音乐,508=汽水音乐,341=华为音乐,75=AppleMusic,98=Spotify,102=Youtube,149=抖音,132=咪咕音乐", required = false) Integer platId,
            @ToolParam(description = "授权有效状态，可选 true/false", required = false) Boolean authValid,
            @ToolParam(description = "链接有效状态，可选 true/false", required = false) Boolean linkValid,
            @ToolParam(description = "关键词模糊搜索，可选", required = false) String keyword,
            @ToolParam(description = "热度筛选：rising=QQ音乐收藏量连续上涨，可选", required = false) String hotSongFilter,
            @ToolParam(description = "侵权类型：creator=作词作曲侵权，lyric=歌词信息侵权，可选", required = false) String infringementType) {
        Map<String, String> params = params();
        putIfNotNull(params, "query_date_start", queryDateStart);
        putIfNotNull(params, "query_date_end", queryDateEnd);
        putIfNotNull(params, "publish_month_start", publishMonthStart);
        putIfNotNull(params, "publish_month_end", publishMonthEnd);
        putIfNotNull(params, "record_company", recordCompany);
        putIfNotNull(params, "plat_id", platId);
        putIfNotNull(params, "auth_valid", authValid);
        putIfNotNull(params, "link_valid", linkValid);
        putIfNotNull(params, "keyword", keyword);
        putIfNotNull(params, "hot_song_filter", hotSongFilter);
        putIfNotNull(params, "infringement_type", infringementType);
        if (dashiTrackIds != null && !dashiTrackIds.isEmpty()) {
            params.put("dashi_track_ids", joinIds(dashiTrackIds));
        }
        return executeGet("exportInfringing", PATH_PREFIX + "/infringing/export", params);
    }

    // ==================== 下拉选项 ====================

    @Tool(description = "【下拉选项·唱片公司】查询唱片公司下拉选项（distinct company_name）。"
            + "用于侵权页筛选下拉框填充。"
            + "参数：keyword（公司名模糊匹配关键字，可选；为空返回全量 distinct 列表）。"
            + "返回：选项列表（非分页）")
    public String listRecordCompanies(
            @ToolParam(description = "公司名模糊匹配关键字，可选", required = false) String keyword) {
        Map<String, String> params = params();
        putIfNotNull(params, "keyword", keyword);
        return executeGet("listRecordCompanies", PATH_PREFIX + "/infringing/record-companies", params);
    }

    @Tool(description = "【下拉选项·监控歌曲】查询监控歌曲下拉选项（distinct dashi_track.track_name）。"
            + "用于侵权页歌曲筛选下拉框填充。"
            + "参数：keyword（歌曲名模糊匹配关键字，可选；为空返回全量 distinct 列表）。"
            + "返回：选项列表（非分页）")
    public String listMonitorSongs(
            @ToolParam(description = "歌曲名模糊匹配关键字，可选", required = false) String keyword) {
        Map<String, String> params = params();
        putIfNotNull(params, "keyword", keyword);
        return executeGet("listMonitorSongs", PATH_PREFIX + "/infringing/monitor-songs", params);
    }

    @Tool(description = "【下拉选项·平台】查询侵权页平台下拉选项（从监控表 distinct plat_id，关联 platform 表获取 name）。"
            + "用于侵权页平台筛选下拉框填充，返回的 id 可作为 plat_id 筛选参数。无参数。"
            + "返回：选项列表（非分页）")
    public String listPlatformOptions() {
        return executeGet("listPlatformOptions", PATH_PREFIX + "/infringing/platforms", params());
    }

    // ==================== 私有辅助方法 ====================

    /**
     * 向 body Map 中放入非 null 值（snake_case key）。
     * 用于 POST/PUT 请求体，避免传输无意义字段。
     */
    private void putIfNotNullBody(Map<String, Object> body, String key, Object value) {
        if (value != null) {
            body.put(key, value);
        }
    }

    /**
     * 将 ID 列表序列化为逗号分隔字符串。
     * center-data 的 dashi_track_ids 参数支持逗号分隔形式。
     */
    private String joinIds(List<Integer> ids) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) {
                sb.append(",");
            }
            sb.append(ids.get(i));
        }
        return sb.toString();
    }

    /**
     * 执行带 query 参数的 PUT 请求（用于 update-auto-collect 接口，参数走 @RequestParam）。
     * 由于基类 executePut 只支持 body 形式，这里将 query 参数拼接到 path 上。
     */
    private String executePutWithQuery(String toolName, String path, Map<String, String> params) {
        StringBuilder url = new StringBuilder(path);
        if (params != null && !params.isEmpty()) {
            url.append("?");
            boolean first = true;
            for (Map.Entry<String, String> entry : params.entrySet()) {
                if (!first) {
                    url.append("&");
                }
                url.append(entry.getKey()).append("=").append(entry.getValue());
                first = false;
            }
        }
        return executePut(toolName, url.toString(), null);
    }
}
