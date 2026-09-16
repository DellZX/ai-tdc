package com.aitdc.mcp.tool;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.client.TdcApiClient;
import com.aitdc.service.mcp.McpToolLogService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 重点艺人管理工具集：对应 center-data 后端 ArtistManagerController。
 * 涵盖：艺人列表与收藏、艺人详情各维度数据（平台粉丝、热搜、榜单排名、社媒内容、
 * 粉丝分析、歌单收录、音乐作品、歌曲、演出、指数、时间线、风格分析、QQ歌曲指数、全链接）、
 * 艺人资料查询与保存、平台验证与平台锁定。
 *
 * <p>对应 center-data 后端路径前缀：/center-data/backend/artist-manager
 *
 * <p>说明：profile/import-check、profile/import-fetch 为上传类接口，不适合 MCP 工具，未包含。
 *
 * @author ai-tdc
 * @date 2026-09-17
 */
@Component
public class ArtistManagerTools extends BaseTdcTools {

    private static final String PATH_PREFIX = "/backend/artist-manager";

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    public ArtistManagerTools(TdcApiClient tdcApiClient, McpToolLogService mcpToolLogService) {
        super(tdcApiClient, mcpToolLogService);
    }

    // ==================== 艺人列表与收藏 ====================

    @Tool(description = "【重点艺人·列表】查询重点艺人列表，支持关键词搜索、综合分/周热度分区间过滤、"
            + "只看我收藏的艺人过滤、排序与分页。"
            + "当用户想浏览或搜索重点艺人、查看艺人综合分与周热度排名时使用。"
            + "参数：keyword（艺人名称关键词，可选）、artist_id（艺人ID精确过滤，可选）、"
            + "fav_filter（收藏过滤：all=全部/my_fav=只看我收藏的，默认all）、"
            + "overall_score_min（综合分下限，可选）、overall_score_max（综合分上限，可选）、"
            + "weekly_heat_score_min（周热度分下限，可选）、weekly_heat_score_max（周热度分上限，可选）、"
            + "sort_by（排序字段：overall_score=综合分/weekly_heat_score=周热度分，默认overall_score）、"
            + "sort_order（排序方向，asc/desc，默认desc）、page_num（页码，默认1）、page_size（每页条数，默认40）")
    public String queryArtists(
            @ToolParam(description = "艺人名称关键词，可选", required = false) String keyword,
            @ToolParam(description = "艺人ID精确过滤，可选", required = false) Integer artistId,
            @ToolParam(description = "收藏过滤：all=全部/my_fav=只看我收藏的，默认all", required = false) String favFilter,
            @ToolParam(description = "综合分下限，可选", required = false) String overallScoreMin,
            @ToolParam(description = "综合分上限，可选", required = false) String overallScoreMax,
            @ToolParam(description = "周热度分下限，可选", required = false) String weeklyHeatScoreMin,
            @ToolParam(description = "周热度分上限，可选", required = false) String weeklyHeatScoreMax,
            @ToolParam(description = "排序字段：overall_score=综合分/weekly_heat_score=周热度分，默认overall_score", required = false) String sortBy,
            @ToolParam(description = "排序方向，asc/desc，默认desc", required = false) String sortOrder,
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认40", required = false) Integer pageSize) {
        Map<String, String> params = params();
        putIfNotNull(params, "keyword", keyword);
        putIfNotNull(params, "artist_id", artistId);
        putIfNotNull(params, "fav_filter", favFilter != null ? favFilter : "all");
        putIfNotNull(params, "overall_score_min", overallScoreMin);
        putIfNotNull(params, "overall_score_max", overallScoreMax);
        putIfNotNull(params, "weekly_heat_score_min", weeklyHeatScoreMin);
        putIfNotNull(params, "weekly_heat_score_max", weeklyHeatScoreMax);
        putIfNotNull(params, "sort_by", sortBy != null ? sortBy : "overall_score");
        putIfNotNull(params, "sort_order", sortOrder != null ? sortOrder : "desc");
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 40);
        return executeGet("queryArtists", PATH_PREFIX + "/artists", params);
    }

    @Tool(description = "【重点艺人·收藏】收藏或取消收藏指定艺人。"
            + "当用户说\"关注/收藏这个艺人\"或\"取消关注/取消收藏这个艺人\"时使用。"
            + "参数：artist_id（艺人ID，必填）、action（操作动作，必填：add=收藏/remove=取消收藏）")
    public String updateArtistFavorite(
            @ToolParam(description = "艺人ID") Integer artistId,
            @ToolParam(description = "操作动作：add=收藏/remove=取消收藏") String action) {
        // 后端 @RequestBody 反序列化为 snake_case 契约（与 center-data 前端一致）
        Map<String, Object> body = new HashMap<>();
        body.put("artist_id", artistId);
        body.put("action", action);
        return executePost("updateArtistFavorite", PATH_PREFIX + "/favorite", body);
    }

    // ==================== 艺人详情-概览 ====================

    @Tool(description = "【重点艺人·详情概览】查询艺人详情页上下文数据，含艺人基本信息、"
            + "各平台账号列表、当前用户收藏状态等。"
            + "当用户想查看某艺人的详情页整体信息或平台账号分布时使用。"
            + "参数：artist_id（艺人ID，必填）")
    public String getArtistDetailContext(
            @ToolParam(description = "艺人ID") Integer artistId) {
        Map<String, String> params = params();
        params.put("artist_id", String.valueOf(artistId));
        return executeGet("getArtistDetailContext", PATH_PREFIX + "/detail/context", params);
    }

    @Tool(description = "【重点艺人·详情概览】查询艺人最新一期的核心看板数据（综合分、周热度等最新指标）。"
            + "当用户想查看某艺人最新成绩概览时使用。"
            + "参数：artist_id（艺人ID，必填）")
    public String getArtistLatestDashboard(
            @ToolParam(description = "艺人ID") Integer artistId) {
        Map<String, String> params = params();
        params.put("artist_id", String.valueOf(artistId));
        return executeGet("getArtistLatestDashboard", PATH_PREFIX + "/detail/latest", params);
    }

    @Tool(description = "【重点艺人·详情概览】查询重点艺人最新一期的榜单发布信息（期次/发布ID等）。"
            + "当用户想知道最新一期评分数据对应哪个发布批次时使用。无参数。")
    public String getLatestScoreRelease() {
        return executeGet("getLatestScoreRelease", PATH_PREFIX + "/detail/latest/release", null);
    }

    @Tool(description = "【重点艺人·详情概览】查询艺人最新成绩单（评分卡明细）。"
            + "当用户想查看某艺人最新评分构成明细时使用。"
            + "参数：artist_id（艺人ID，必填）、as_of_release_id（指定发布批次ID，不传则取最新一期，可选）")
    public String getLatestScorecard(
            @ToolParam(description = "艺人ID") Integer artistId,
            @ToolParam(description = "指定发布批次ID，不传则取最新一期，可选", required = false) String asOfReleaseId) {
        Map<String, String> params = params();
        params.put("artist_id", String.valueOf(artistId));
        putIfNotNull(params, "as_of_release_id", asOfReleaseId);
        return executeGet("getLatestScorecard", PATH_PREFIX + "/detail/latest/scorecard", params);
    }

    // ==================== 艺人详情-平台数据 ====================

    @Tool(description = "【重点艺人·平台数据】查询艺人各平台粉丝数及指定日期范围内粉丝变化趋势。"
            + "当用户想查看某艺人在各平台的粉丝量或粉丝增长趋势时使用。"
            + "参数：artist_id（艺人ID，必填）、start_date（起始日期，yyyy-MM-dd，可选）、"
            + "end_date（结束日期，yyyy-MM-dd，可选）")
    public String getArtistPlatformFans(
            @ToolParam(description = "艺人ID") Integer artistId,
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd，可选", required = false) String endDate) {
        Map<String, String> params = params();
        params.put("artist_id", String.valueOf(artistId));
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        return executeGet("getArtistPlatformFans", PATH_PREFIX + "/detail/platform-fans", params);
    }

    @Tool(description = "【重点艺人·平台数据】查询艺人关联的热搜记录列表，支持平台过滤与分页。"
            + "当用户想查看某艺人上过哪些热搜时使用。"
            + "参数：artist_id（艺人ID，必填）、start_date（起始日期，yyyy-MM-dd，可选）、"
            + "end_date（结束日期，yyyy-MM-dd，可选）、platform_id（平台ID，可选，"
            + "本接口使用" + BaseTdcTools.PLAT_INTERNAL_ENUM + "）、"
            + "page_num（页码，默认1）、page_size（每页条数，默认40）")
    public String queryArtistHotSearch(
            @ToolParam(description = "艺人ID") Integer artistId,
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd，可选", required = false) String endDate,
            @ToolParam(description = "平台ID，可选。本接口使用" + BaseTdcTools.PLAT_INTERNAL_ENUM, required = false) Integer platformId,
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认40", required = false) Integer pageSize) {
        Map<String, String> params = params();
        params.put("artist_id", String.valueOf(artistId));
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        putIfNotNull(params, "platform_id", platformId);
        putIfNotNull(params, "page_num", pageNum);
        putIfNotNull(params, "page_size", pageSize);
        return executeGet("queryArtistHotSearch", PATH_PREFIX + "/detail/hot-search", params);
    }

    @Tool(description = "【重点艺人·平台数据】查询艺人各榜单排名明细列表，支持平台、日期范围过滤与排序分页。"
            + "当用户想查看某艺人在各榜单的历史排名明细时使用。"
            + "参数：artist_id（艺人ID，必填）、start_date（起始日期，yyyy-MM-dd，可选）、"
            + "end_date（结束日期，yyyy-MM-dd，可选）、platform_id（平台ID，可选，"
            + "本接口使用" + BaseTdcTools.PLAT_INTERNAL_ENUM + "）、"
            + "sort_field（排序字段：inlist_count=在榜次数/rank=最好名次，可选）、"
            + "sort_order（排序方向，asc/desc，可选）、page_num（页码，默认1）、page_size（每页条数，默认40）")
    public String queryChartRankings(
            @ToolParam(description = "艺人ID") Integer artistId,
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd，可选", required = false) String endDate,
            @ToolParam(description = "平台ID，可选。本接口使用" + BaseTdcTools.PLAT_INTERNAL_ENUM, required = false) Integer platformId,
            @ToolParam(description = "排序字段：inlist_count=在榜次数/rank=最好名次，可选", required = false) String sortField,
            @ToolParam(description = "排序方向，asc/desc，可选", required = false) String sortOrder,
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认40", required = false) Integer pageSize) {
        Map<String, String> params = params();
        params.put("artist_id", String.valueOf(artistId));
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        putIfNotNull(params, "platform_id", platformId);
        putIfNotNull(params, "sort_field", sortField);
        putIfNotNull(params, "sort_order", sortOrder);
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 40);
        return executeGet("queryChartRankings", PATH_PREFIX + "/detail/chart-rankings", params);
    }

    @Tool(description = "【重点艺人·平台数据】查询艺人各榜单排名汇总（按榜单分组的最优排名、在榜次数等汇总指标）。"
            + "当用户想看某艺人上榜情况的汇总视图时使用。"
            + "参数：artist_id（艺人ID，必填）、start_date（起始日期，yyyy-MM-dd，可选）、"
            + "end_date（结束日期，yyyy-MM-dd，可选）、platform_id（平台ID，可选，"
            + "本接口使用" + BaseTdcTools.PLAT_INTERNAL_ENUM + "）、"
            + "page_size（每榜单返回条数，默认5）")
    public String getChartRankingSummary(
            @ToolParam(description = "艺人ID") Integer artistId,
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd，可选", required = false) String endDate,
            @ToolParam(description = "平台ID，可选。本接口使用" + BaseTdcTools.PLAT_INTERNAL_ENUM, required = false) Integer platformId,
            @ToolParam(description = "每榜单返回条数，默认5", required = false) Integer pageSize) {
        Map<String, String> params = params();
        params.put("artist_id", String.valueOf(artistId));
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        putIfNotNull(params, "platform_id", platformId);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 5);
        return executeGet("getChartRankingSummary", PATH_PREFIX + "/detail/chart-ranking-summary", params);
    }

    @Tool(description = "【重点艺人·平台数据】查询艺人社交平台内容列表（微博/抖音/B站/小红书），支持分页。"
            + "当用户想查看某艺人在社交平台发布的内容或互动数据时使用。"
            + "参数：artist_id（艺人ID，必填）、platform_id（社交平台ID，必填，"
            + "仅允许：6=微博/7=抖音/18=B站/19=小红书）、page_num（页码，默认1）、page_size（每页条数，默认40）")
    public String querySocialFeed(
            @ToolParam(description = "艺人ID") Integer artistId,
            @ToolParam(description = "社交平台ID，仅允许：6=微博/7=抖音/18=B站/19=小红书") Integer platformId,
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认40", required = false) Integer pageSize) {
        Map<String, String> params = params();
        params.put("artist_id", String.valueOf(artistId));
        params.put("platform_id", String.valueOf(platformId));
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 40);
        return executeGet("querySocialFeed", PATH_PREFIX + "/detail/social-feed", params);
    }

    @Tool(description = "【重点艺人·平台数据】查询某条社交平台内容（微博/抖音/B站/小红书）的互动数据趋势。"
            + "当用户想查看某条社媒内容随时间的点赞/评论/转发变化时使用，item_id 通常来自社媒内容列表。"
            + "参数：platform_id（社交平台ID，必填，仅允许：6=微博/7=抖音/18=B站/19=小红书）、"
            + "item_id（内容条目ID，必填）、start_date（起始日期，yyyy-MM-dd，可选）、"
            + "end_date（结束日期，yyyy-MM-dd，可选）")
    public String querySocialFeedTrend(
            @ToolParam(description = "社交平台ID，仅允许：6=微博/7=抖音/18=B站/19=小红书") Integer platformId,
            @ToolParam(description = "内容条目ID") String itemId,
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd，可选", required = false) String endDate) {
        Map<String, String> params = params();
        params.put("platform_id", String.valueOf(platformId));
        params.put("item_id", itemId);
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        return executeGet("querySocialFeedTrend", PATH_PREFIX + "/detail/social-feed-trend", params);
    }

    @Tool(description = "【重点艺人·平台数据】查询艺人微博舆情数据（情感倾向及微博明细），支持分页。"
            + "当用户想了解某艺人的微博口碑/正负面舆情时使用。"
            + "参数：artist_id（艺人ID，必填）、page_num（页码，默认1）、page_size（每页条数，默认40）")
    public String getWeiboSentiment(
            @ToolParam(description = "艺人ID") Integer artistId,
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认40", required = false) Integer pageSize) {
        Map<String, String> params = params();
        params.put("artist_id", String.valueOf(artistId));
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 40);
        return executeGet("getWeiboSentiment", PATH_PREFIX + "/detail/weibo-sentiment", params);
    }

    @Tool(description = "【重点艺人·平台数据】查询艺人粉丝画像分析（性别/年龄/地域等维度）。"
            + "当用户想了解某艺人粉丝的人群画像时使用。"
            + "参数：artist_id（艺人ID，必填）、platform_id（平台ID，可选，仅允许：3=网易云/6=微博/4=秀动，"
            + "不传则返回全部支持平台）")
    public String getFanAnalysis(
            @ToolParam(description = "艺人ID") Integer artistId,
            @ToolParam(description = "平台ID，可选，仅允许：3=网易云/6=微博/4=秀动", required = false) Integer platformId) {
        Map<String, String> params = params();
        params.put("artist_id", String.valueOf(artistId));
        putIfNotNull(params, "platform_id", platformId);
        return executeGet("getFanAnalysis", PATH_PREFIX + "/detail/fan-analysis", params);
    }

    @Tool(description = "【重点艺人·平台数据】查询艺人歌曲被各平台歌单收录的明细列表，支持平台过滤与分页。"
            + "当用户想看某艺人的歌曲被哪些歌单收录时使用。"
            + "参数：artist_id（艺人ID，必填）、page_num（页码，默认1）、page_size（每页条数，默认40）、"
            + "platform_id（平台ID，可选，本接口使用" + BaseTdcTools.PLAT_INTERNAL_ENUM + "）")
    public String getPlatformPlaylists(
            @ToolParam(description = "艺人ID") Integer artistId,
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认40", required = false) Integer pageSize,
            @ToolParam(description = "平台ID，可选。本接口使用" + BaseTdcTools.PLAT_INTERNAL_ENUM, required = false) Integer platformId) {
        Map<String, String> params = params();
        params.put("artist_id", String.valueOf(artistId));
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 40);
        putIfNotNull(params, "platform_id", platformId);
        return executeGet("getPlatformPlaylists", PATH_PREFIX + "/detail/platform-playlists", params);
    }

    // ==================== 艺人详情-音乐作品与歌曲 ====================

    @Tool(description = "【重点艺人·音乐作品】查询艺人音乐作品（专辑）列表及互动指标，支持日期、平台过滤与排序分页。"
            + "当用户想查看某艺人发行过哪些专辑及其评论/分享/收藏等表现时使用。"
            + "参数：artist_id（艺人ID，必填）、start_date（起始日期，yyyy-MM-dd，可选）、"
            + "end_date（结束日期，yyyy-MM-dd，可选）、"
            + "sort_field（排序字段：release_date=发行日期/track_num=曲目数/netease_comment_count=网易评论数/"
            + "netease_share_count=网易分享数/netease_subscription_count=网易收藏数/"
            + "netease_track_comment_total=网易歌曲评论总数/qq_like_count=QQ点赞数/qq_comment_count=QQ评论数，可选）、"
            + "sort_order（排序方向，asc/desc，可选）、page_num（页码，默认1）、page_size（每页条数，默认40）、"
            + "platform_id（平台ID，可选，本接口使用" + BaseTdcTools.PLAT_INTERNAL_ENUM + "）")
    public String getMusicWorks(
            @ToolParam(description = "艺人ID") Integer artistId,
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd，可选", required = false) String endDate,
            @ToolParam(description = "排序字段：release_date=发行日期/track_num=曲目数/netease_comment_count=网易评论数/"
                    + "netease_share_count=网易分享数/netease_subscription_count=网易收藏数/"
                    + "netease_track_comment_total=网易歌曲评论总数/qq_like_count=QQ点赞数/qq_comment_count=QQ评论数，可选",
                    required = false) String sortField,
            @ToolParam(description = "排序方向，asc/desc，可选", required = false) String sortOrder,
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认40", required = false) Integer pageSize,
            @ToolParam(description = "平台ID，可选。本接口使用" + BaseTdcTools.PLAT_INTERNAL_ENUM, required = false) Integer platformId) {
        Map<String, String> params = params();
        params.put("artist_id", String.valueOf(artistId));
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        putIfNotNull(params, "sort_field", sortField);
        putIfNotNull(params, "sort_order", sortOrder);
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 40);
        putIfNotNull(params, "platform_id", platformId);
        return executeGet("getMusicWorks", PATH_PREFIX + "/detail/music-works", params);
    }

    @Tool(description = "【重点艺人·音乐作品】查询某张专辑（音乐作品）在指定日期范围内的互动指标趋势。"
            + "当用户想看某张专辑评论/分享/收藏随时间的变化时使用，album_key 通常来自音乐作品列表。"
            + "参数：artist_id（艺人ID，必填）、album_key（专辑唯一标识，必填）、"
            + "start_date（起始日期，yyyy-MM-dd，必填）、end_date（结束日期，yyyy-MM-dd，必填）")
    public String getMusicWorkTrend(
            @ToolParam(description = "艺人ID") Integer artistId,
            @ToolParam(description = "专辑唯一标识") String albumKey,
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd") String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd") String endDate) {
        Map<String, String> params = params();
        params.put("artist_id", String.valueOf(artistId));
        params.put("album_key", albumKey);
        params.put("start_date", startDate);
        params.put("end_date", endDate);
        return executeGet("getMusicWorkTrend", PATH_PREFIX + "/detail/music-work-trend", params);
    }

    @Tool(description = "【重点艺人·音乐作品】查询艺人歌曲列表及播放等表现指标，支持日期过滤与排序分页。"
            + "当用户想查看某艺人有哪些歌曲及其数据表现时使用。"
            + "参数：artist_id（艺人ID，必填）、start_date（起始日期，yyyy-MM-dd，可选）、"
            + "end_date（结束日期，yyyy-MM-dd，可选）、"
            + "sort_field（排序字段：release_date=发行日期/track_name=歌曲名/album_name=专辑名/label_name=厂牌，可选）、"
            + "sort_order（排序方向，asc/desc，可选）、page_num（页码，默认1）、page_size（每页条数，默认20）")
    public String getArtistTracks(
            @ToolParam(description = "艺人ID") Integer artistId,
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd，可选", required = false) String endDate,
            @ToolParam(description = "排序字段：release_date=发行日期/track_name=歌曲名/album_name=专辑名/label_name=厂牌，可选",
                    required = false) String sortField,
            @ToolParam(description = "排序方向，asc/desc，可选", required = false) String sortOrder,
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认20", required = false) Integer pageSize) {
        Map<String, String> params = params();
        params.put("artist_id", String.valueOf(artistId));
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        putIfNotNull(params, "sort_field", sortField);
        putIfNotNull(params, "sort_order", sortOrder);
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 20);
        return executeGet("getArtistTracks", PATH_PREFIX + "/detail/tracks", params);
    }

    @Tool(description = "【重点艺人·音乐作品】查询某首歌曲在指定日期范围内的表现趋势。"
            + "当用户想看某首歌数据随时间的变化时使用，track_key 通常来自歌曲列表。"
            + "参数：artist_id（艺人ID，必填）、track_key（歌曲唯一标识，必填）、"
            + "start_date（起始日期，yyyy-MM-dd，必填）、end_date（结束日期，yyyy-MM-dd，必填）")
    public String getArtistTrackTrend(
            @ToolParam(description = "艺人ID") Integer artistId,
            @ToolParam(description = "歌曲唯一标识") String trackKey,
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd") String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd") String endDate) {
        Map<String, String> params = params();
        params.put("artist_id", String.valueOf(artistId));
        params.put("track_key", trackKey);
        params.put("start_date", startDate);
        params.put("end_date", endDate);
        return executeGet("getArtistTrackTrend", PATH_PREFIX + "/detail/track-trend", params);
    }

    // ==================== 艺人详情-演出与指数 ====================

    @Tool(description = "【重点艺人·演出】查询艺人演出活动概览列表，支持关键词、演出类型、日期、平台过滤与分页。"
            + "当用户想查看某艺人的演出场次、票房等演出表现时使用。"
            + "参数：artist_id（艺人ID，必填）、keyword（演出/活动名称关键词，可选）、"
            + "performance_type_id（演出类型ID，可选）、start_date（起始日期，yyyy-MM-dd，可选）、"
            + "end_date（结束日期，yyyy-MM-dd，可选）、platform_id（票务平台ID，可选，"
            + "本接口使用" + BaseTdcTools.PLAT_INTERNAL_ENUM + "）、"
            + "sort_order（按日期排序方向，asc/desc，默认desc）、page_num（页码，默认1）、page_size（每页条数，默认20）")
    public String queryArtistPerformances(
            @ToolParam(description = "艺人ID") Integer artistId,
            @ToolParam(description = "演出/活动名称关键词，可选", required = false) String keyword,
            @ToolParam(description = "演出类型ID，可选", required = false) Integer performanceTypeId,
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd，可选", required = false) String endDate,
            @ToolParam(description = "票务平台ID，可选。本接口使用" + BaseTdcTools.PLAT_INTERNAL_ENUM, required = false) Integer platformId,
            @ToolParam(description = "按日期排序方向，asc/desc，默认desc", required = false) String sortOrder,
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认20", required = false) Integer pageSize) {
        Map<String, String> params = params();
        params.put("artist_id", String.valueOf(artistId));
        putIfNotNull(params, "keyword", keyword);
        putIfNotNull(params, "performance_type_id", performanceTypeId);
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        putIfNotNull(params, "platform_id", platformId);
        putIfNotNull(params, "sort_order", sortOrder != null ? sortOrder : "desc");
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 20);
        return executeGet("queryArtistPerformances", PATH_PREFIX + "/detail/performances", params);
    }

    @Tool(description = "【重点艺人·指数】查询艺人各维度指数数据（如热度/传播/口碑等指数）及日期范围趋势。"
            + "当用户想查看某艺人的综合指数表现时使用。"
            + "参数：artist_id（艺人ID，必填）、start_date（起始日期，yyyy-MM-dd，可选）、"
            + "end_date（结束日期，yyyy-MM-dd，可选）")
    public String getArtistIndices(
            @ToolParam(description = "艺人ID") Integer artistId,
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd，可选", required = false) String endDate) {
        Map<String, String> params = params();
        params.put("artist_id", String.valueOf(artistId));
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        return executeGet("getArtistIndices", PATH_PREFIX + "/detail/indices", params);
    }

    @Tool(description = "【重点艺人·指数】查询艺人大事记时间线（重要事件节点），支持日期范围过滤。"
            + "当用户想了解某艺人职业生涯关键节点或近期大事件时使用。"
            + "参数：artist_id（艺人ID，必填）、start_date（起始日期，yyyy-MM-dd，可选）、"
            + "end_date（结束日期，yyyy-MM-dd，可选）")
    public String getArtistTimeline(
            @ToolParam(description = "艺人ID") Integer artistId,
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd，可选", required = false) String endDate) {
        Map<String, String> params = params();
        params.put("artist_id", String.valueOf(artistId));
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        return executeGet("getArtistTimeline", PATH_PREFIX + "/detail/timeline", params);
    }

    @Tool(description = "【重点艺人·指数】查询艺人风格分析数据（曲风/标签等维度占比）。"
            + "当用户想了解某艺人的音乐风格构成时使用。"
            + "参数：artist_id（艺人ID，必填）")
    public String getStyleAnalysis(
            @ToolParam(description = "艺人ID") Integer artistId) {
        Map<String, String> params = params();
        params.put("artist_id", String.valueOf(artistId));
        return executeGet("getStyleAnalysis", PATH_PREFIX + "/detail/style-analysis", params);
    }

    @Tool(description = "【重点艺人·指数】查询艺人歌曲在QQ音乐的历史最高指数明细列表，支持日期、排序与分页。"
            + "当用户想查看某艺人各歌曲的QQ指数表现时使用。"
            + "参数：artist_id（艺人ID，必填）、start_date（起始日期，yyyy-MM-dd，可选）、"
            + "end_date（结束日期，yyyy-MM-dd，可选）、"
            + "sort_field（排序字段：max_score_history=历史最高指数/max_score_range=区间最高指数，可选）、"
            + "sort_order（排序方向，asc/desc，可选）、page_num（页码，默认1）、page_size（每页条数，默认40）")
    public String getQqSongIndex(
            @ToolParam(description = "艺人ID") Integer artistId,
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd，可选", required = false) String endDate,
            @ToolParam(description = "排序字段：max_score_history=历史最高指数/max_score_range=区间最高指数，可选",
                    required = false) String sortField,
            @ToolParam(description = "排序方向，asc/desc，可选", required = false) String sortOrder,
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认40", required = false) Integer pageSize) {
        Map<String, String> params = params();
        params.put("artist_id", String.valueOf(artistId));
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        putIfNotNull(params, "sort_field", sortField);
        putIfNotNull(params, "sort_order", sortOrder);
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 40);
        return executeGet("getQqSongIndex", PATH_PREFIX + "/detail/qq-song-index", params);
    }

    @Tool(description = "【重点艺人·指数】查询某首歌的QQ音乐指数趋势。"
            + "当用户想看某首歌QQ指数随时间的变化时使用，track_id 通常来自QQ歌曲指数列表。"
            + "参数：track_id（歌曲ID，必填）、start_date（起始日期，yyyy-MM-dd，可选）、"
            + "end_date（结束日期，yyyy-MM-dd，可选）")
    public String getQqSongIndexTrend(
            @ToolParam(description = "歌曲ID") String trackId,
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd，可选", required = false) String endDate) {
        Map<String, String> params = params();
        params.put("track_id", trackId);
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        return executeGet("getQqSongIndexTrend", PATH_PREFIX + "/detail/qq-song-index/trend", params);
    }

    // ==================== 艺人详情-链接与资料 ====================

    @Tool(description = "【重点艺人·资料】查询艺人在各平台的全部账号链接。"
            + "当用户想获取某艺人所有平台主页/账号链接时使用。"
            + "参数：artist_id（艺人ID，必填）")
    public String getArtistAllLinks(
            @ToolParam(description = "艺人ID") Integer artistId) {
        Map<String, String> params = params();
        params.put("artist_id", String.valueOf(artistId));
        return executeGet("getArtistAllLinks", PATH_PREFIX + "/detail/all-links", params);
    }

    @Tool(description = "【重点艺人·资料】查询艺人资料页详情（含资料头信息与平台链接列表）。"
            + "当用户想查看某艺人完整资料档案时使用。"
            + "参数：artist_id（艺人ID字符串，必填，与艺人列表返回的 artist_id 一致）")
    public String getArtistProfile(
            @ToolParam(description = "艺人ID字符串") String artistId) {
        Map<String, String> params = params();
        params.put("artist_id", artistId);
        return executeGet("getArtistProfile", PATH_PREFIX + "/profile", params);
    }

    @Tool(description = "【重点艺人·资料】校验艺人平台链接是否有效（验证主页地址与平台账号的对应关系）。"
            + "当用户在保存艺人资料前想验证某平台链接是否正确时使用。"
            + "参数：url（平台主页地址，可选）、plat_id（平台ID，可选，"
            + "本接口使用" + BaseTdcTools.PLAT_INTERNAL_ENUM + "）、"
            + "third_id（平台账号第三方ID，可选）、artist_id（艺人ID，可选）")
    public String verifyArtistPlatform(
            @ToolParam(description = "平台主页地址，可选", required = false) String url,
            @ToolParam(description = "平台ID，可选。本接口使用" + BaseTdcTools.PLAT_INTERNAL_ENUM, required = false) Integer platId,
            @ToolParam(description = "平台账号第三方ID，可选", required = false) String thirdId,
            @ToolParam(description = "艺人ID，可选", required = false) Integer artistId) {
        // 后端 ArtistPlatformVerifyParam 用 @JsonProperty("plat_id") 显式声明 JSON key
        Map<String, Object> body = new HashMap<>();
        putBodyIfNotNull(body, "url", url);
        putBodyIfNotNull(body, "plat_id", platId);
        putBodyIfNotNull(body, "third_id", thirdId);
        putBodyIfNotNull(body, "artist_id", artistId);
        return executePost("verifyArtistPlatform", PATH_PREFIX + "/platform/verify", body);
    }

    @Tool(description = "【重点艺人·资料】保存艺人资料（一次性提交资料头修改、新增平台链接、删除链接、平台锁定变更）。"
            + "当用户想编辑艺人名称/头像、增删平台账号链接或调整链接锁定状态时使用。"
            + "参数：artist_id（艺人ID，必填）、header_name（艺人名称修改，可选）、"
            + "header_image（艺人头像图片地址修改，可选）、"
            + "added_links_json（新增平台链接JSON数组字符串，可选，每个元素："
            + "{\"plat_id\":平台ID,\"third_id\":\"平台账号ID\",\"third_mid\":\"第三方mid\","
            + "\"third_snsid\":\"第三方snsid\",\"platform_url\":\"主页地址\",\"name\":\"账号名\",\"image\":\"头像\"}，"
            + "plat_id 使用" + BaseTdcTools.PLAT_INTERNAL_ENUM + "）、"
            + "deleted_ids（要删除的链接ID，逗号分隔，可选）、"
            + "lock_changes_json（平台锁定变更JSON数组字符串，可选，每个元素："
            + "{\"platform_id\":平台ID,\"is_locked\":true或false}）")
    public String saveArtistProfile(
            @ToolParam(description = "艺人ID") Integer artistId,
            @ToolParam(description = "艺人名称修改，可选", required = false) String headerName,
            @ToolParam(description = "艺人头像图片地址修改，可选", required = false) String headerImage,
            @ToolParam(description = "新增平台链接JSON数组字符串，可选，元素含 plat_id/third_id/third_mid/third_snsid/platform_url/name/image",
                    required = false) String addedLinksJson,
            @ToolParam(description = "要删除的链接ID，逗号分隔，可选", required = false) String deletedIds,
            @ToolParam(description = "平台锁定变更JSON数组字符串，可选，元素含 platform_id/is_locked", required = false) String lockChangesJson) {
        // 后端 ArtistProfileSaveParam 为嵌套结构（@JsonNaming snake_case），在此组装终态 body
        Map<String, Object> body = new HashMap<>();
        body.put("artist_id", artistId);

        Map<String, Object> artistHeader = new HashMap<>();
        putBodyIfNotNull(artistHeader, "name", headerName);
        putBodyIfNotNull(artistHeader, "image", headerImage);
        if (!artistHeader.isEmpty()) {
            body.put("artist_header", artistHeader);
        }

        List<Map<String, Object>> addedLinks = parseJsonArray(addedLinksJson, "added_links_json");
        if (addedLinks != null) {
            body.put("added_links", addedLinks);
        }

        Set<Integer> deletedIdSet = parseIntSet(deletedIds);
        if (deletedIdSet != null) {
            body.put("deleted_ids", new ArrayList<>(deletedIdSet));
        }

        List<Map<String, Object>> lockChanges = parseJsonArray(lockChangesJson, "lock_changes_json");
        if (lockChanges != null) {
            body.put("lock_changes", lockChanges);
        }

        return executePost("saveArtistProfile", PATH_PREFIX + "/profile/save", body);
    }

    @Tool(description = "【重点艺人·资料】切换艺人某平台账号链接的锁定状态（锁定后该链接不被自动更新覆盖）。"
            + "当用户想锁定/解锁某艺人在某平台的账号链接时使用。"
            + "参数：artist_id（艺人ID，必填）、platform_id（平台ID，必填，"
            + "本接口使用" + BaseTdcTools.PLAT_INTERNAL_ENUM + "）、"
            + "locked（目标状态，必填：true=锁定/false=解锁）")
    public String toggleArtistPlatformLock(
            @ToolParam(description = "艺人ID") Integer artistId,
            @ToolParam(description = "平台ID。本接口使用" + BaseTdcTools.PLAT_INTERNAL_ENUM) Integer platformId,
            @ToolParam(description = "目标状态：true=锁定/false=解锁") Boolean locked) {
        Map<String, Object> body = new HashMap<>();
        body.put("artist_id", artistId);
        body.put("platform_id", platformId);
        body.put("locked", locked);
        return executePost("toggleArtistPlatformLock", PATH_PREFIX + "/platform/lock", body);
    }

    /**
     * 把大模型传入的 JSON 数组字符串解析为 List<Map<String, Object>>，供嵌套 body 直传。
     * 为空（null/空白）返回 null；格式非法抛出带参数名的业务提示。
     */
    private List<Map<String, Object>> parseJsonArray(String raw, String paramName) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        try {
            return OBJECT_MAPPER.readValue(raw, new TypeReference<List<Map<String, Object>>>() {
            });
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(paramName + " 不是合法的 JSON 数组字符串: " + e.getMessage());
        }
    }

    /** 向 JSON body 中放入非 null 值，避免把无意义空字段传给后端 */
    private void putBodyIfNotNull(Map<String, Object> body, String key, Object value) {
        if (value != null) {
            body.put(key, value);
        }
    }
}
