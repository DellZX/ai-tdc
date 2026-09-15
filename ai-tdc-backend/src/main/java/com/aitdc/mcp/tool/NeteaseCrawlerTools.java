package com.aitdc.mcp.tool;

import java.util.HashMap;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.client.TdcApiClient;
import com.aitdc.service.mcp.McpToolLogService;

/**
 * 网易爬虫工具集。
 * 对应 center-data 后端 4 个网易相关 Controller：
 * <ul>
 *   <li>NeteaseCrawlerController：/center-data/backend/netease/crawler/* 网易爬虫通用接口</li>
 *   <li>NeteaseAdvisorArtistController：/center-data/backend/artist/netease/advisor-artist/* 网易推歌艺人接口</li>
 *   <li>NeteaseTrackCompareController：/center-data/backend/lab-dmh-data/netease/* 网易版权歌曲比对接口</li>
 *   <li>NeteasePlatformSearchController：/center-data/backend/netease/platform-search/* 网易全量曲库平台搜索</li>
 * </ul>
 *
 * <p>URL 拼接规则：base-url 已含 /center-data 前缀（见 application-local.yml），
 * 工具方法路径用 /backend/xxx 即可。</p>
 *
 * <p>参数名约定：Java 形参使用 camelCase（如 songId），
 * 放入 params Map 时使用 snake_case（如 song_id），
 * 与 center-data Controller 的 @RequestParam(name=...) 完全一致。</p>
 *
 * @author ai-tdc
 * @date 2026-08-04
 */
@Component
public class NeteaseCrawlerTools extends BaseTdcTools {

    public NeteaseCrawlerTools(TdcApiClient tdcApiClient, McpToolLogService mcpToolLogService) {
        super(tdcApiClient, mcpToolLogService);
    }

    // ==================== NeteaseCrawlerController：网易爬虫通用接口 ====================

    @Tool(description = "查询网易爬虫队列状态，包括待爬取、已爬取、失败等数量统计。"
            + "当用户想了解网易爬虫任务执行进度或队列堆积情况时使用。无需传入任何参数。")
    public String getQueueStatus() {
        return executeGet("getQueueStatus", "/backend/netease/crawler/queue-status", params());
    }

    @Tool(description = "查询网易趋势指数数据，根据第三方艺人编码返回该艺人在网易云的趋势指数信息。"
            + "当用户想查看某艺人在网易云的趋势指数时使用。"
            + "参数：third_code（第三方艺人编码，必填）")
    public String trendIndex(
            @ToolParam(description = "第三方艺人编码，字符串") String thirdCode) {
        Map<String, Object> body = new HashMap<>();
        body.put("third_code", thirdCode);
        return executePost("trendIndex", "/backend/netease/crawler/trend-index", body);
    }

    @Tool(description = "查询网易付费歌曲生命周期数据，返回某首歌曲在指定时间段内的付费播放、收藏等生命周期指标。"
            + "当用户想分析某首付费歌曲在一段时间内的表现时使用。"
            + "参数：song_id（网易歌曲ID，必填）、start_date（起始日期yyyy-MM-dd，必填）、"
            + "end_date（结束日期yyyy-MM-dd，必填）")
    public String getPaidSongLifecycle(
            @ToolParam(description = "网易歌曲ID，字符串") String songId,
            @ToolParam(description = "起始日期，格式：yyyy-MM-dd") String startDate,
            @ToolParam(description = "结束日期，格式：yyyy-MM-dd" + BaseTdcTools.DATE_RANGE_HALF_OPEN_NOTE) String endDate) {
        Map<String, String> params = params();
        params.put("song_id", songId);
        params.put("start_date", startDate);
        params.put("end_date", endDate);
        return executeGet("getPaidSongLifecycle", "/backend/netease/crawler/paid-song-lifecycle", params);
    }

    @Tool(description = "查询网易歌曲画像数据，包括听众年龄、性别、地区分布等。"
            + "当用户想看某首歌在网易云的听众画像时使用。"
            + "参数：song_id（网易歌曲ID，必填）")
    public String getSongProfile(
            @ToolParam(description = "网易歌曲ID") String songId) {
        Map<String, String> params = params();
        params.put("song_id", songId);
        return executeGet("getSongProfile", "/backend/netease/crawler/song-profile", params);
    }

    @Tool(description = "查询网易歌曲详情数据，包括歌曲名、艺人、专辑、播放量等基础信息。"
            + "当用户想查看某首网易歌曲的详细信息时使用。"
            + "参数：song_id（网易歌曲ID，必填）")
    public String getSongDetail(
            @ToolParam(description = "网易歌曲ID") String songId) {
        Map<String, String> params = params();
        params.put("song_id", songId);
        return executeGet("getSongDetail", "/backend/netease/crawler/song-detail", params);
    }

    @Tool(description = "查询网易歌曲外部榜单数据，返回该歌曲在网易云外部榜单的上榜记录。"
            + "当用户想知道某首歌在网易云上了哪些外部榜单、排名多少时使用。"
            + "参数：song_id（网易歌曲ID，必填）")
    public String getSongToplistOuter(
            @ToolParam(description = "网易歌曲ID") String songId) {
        Map<String, String> params = params();
        params.put("song_id", songId);
        return executeGet("getSongToplistOuter", "/backend/netease/crawler/song-toplist-outer", params);
    }

    @Tool(description = "查询网易歌曲趋势数据，返回指定指标字段（如有效播放指数、修正红心分）随时间变化的趋势曲线。"
            + "当用户想看某首歌的播放指数、收藏分等指标的变化趋势时使用。"
            + "参数：song_id（网易歌曲ID，必填）、field（指标字段，必填，取值为 effectivePlayIndex1d / modifiedLikeScore "
            + "/ avgEffectivePlayIndex7d / modifiedLikeScore7d，对应爬虫契约固定 camelCase，原样透传）")
    public String getSongTrend(
            @ToolParam(description = "网易歌曲ID，字符串") String songId,
            @ToolParam(description = "指标字段，必填，取值：effectivePlayIndex1d（日有效播放指数）/ modifiedLikeScore（修正红心分）/ avgEffectivePlayIndex7d（7日均有效播放指数）/ modifiedLikeScore7d（7日修正红心分）") String field) {
        Map<String, String> params = params();
        params.put("song_id", songId);
        params.put("field", field);
        return executeGet("getSongTrend", "/backend/netease/crawler/song-trend", params);
    }

    @Tool(description = "查询网易实时歌曲汇总数据，返回某首歌的实时播放、收藏等汇总指标。"
            + "当用户想查看某首歌的实时综合数据时使用。"
            + "参数：song_id（网易歌曲ID，必填）")
    public String getRealTimeSongSum(
            @ToolParam(description = "网易歌曲ID") String songId) {
        Map<String, String> params = params();
        params.put("song_id", songId);
        return executeGet("getRealTimeSongSum", "/backend/netease/crawler/real-time-song-sum", params);
    }

    @Tool(description = "查询网易实时歌曲趋势数据，返回某首歌实时指标随时间变化的趋势曲线。"
            + "当用户想看某首歌实时数据的变化趋势时使用。"
            + "参数：song_id（网易歌曲ID，必填）")
    public String getRealTimeSongTrend(
            @ToolParam(description = "网易歌曲ID") String songId) {
        Map<String, String> params = params();
        params.put("song_id", songId);
        return executeGet("getRealTimeSongTrend", "/backend/netease/crawler/real-time-song-trend", params);
    }

    @Tool(description = "查询网易推歌歌曲列表，支持多维度条件筛选（关键词、风格、语种、地域、标签、指标区间、发布日期、排序等）。"
            + "当用户想在网易云的推歌模块筛选候选歌曲列表时使用。"
            + "参数：通过请求体传入选歌条件，JSON key 使用 snake_case，常用字段包括 page_num、page_size、keyword、"
            + "genres（风格列表）、languages（语种列表）、areas（地域列表）、opp_tags（标签列表）、publish_date_start/publish_date_end（发布日期范围）、"
            + "effective_play_index_1d_start/effective_play_index_1d_end（有效播放指数区间）、modified_like_score_start/modified_like_score_end（修正红心分区间）、"
            + "order_field（排序字段）、order_direction（排序方向：asc/desc）")
    public String getNeteaseSongList(
            @ToolParam(description = "选歌条件对象，JSON key 使用 snake_case，包含分页、关键词、多维度筛选、排序等字段") Map<String, Object> param) {
        return executePost("getNeteaseSongList", "/backend/netease/crawler/song-list", param);
    }

    // ==================== NeteaseAdvisorArtistController：网易推歌艺人接口 ====================

    @Tool(description = "查询网易推歌艺人列表，支持按关键词或艺人ID搜索。"
            + "当用户想查看网易推歌艺人库或搜索某个艺人时使用。"
            + "参数：keyword（搜索关键词，可选）、artist_id（网易艺人ID，可选）、"
            + "page（页码，默认0）、limit（每页条数，默认20，最大500）。"
            + "返回：分页列表。")
    public String queryNeteaseArtistList(
            @ToolParam(description = "搜索关键词，可选", required = false) String keyword,
            @ToolParam(description = "网易艺人ID，可选", required = false) String artistId,
            @ToolParam(description = "页码，默认0，" + BaseTdcTools.PAGE_ZERO_BASED_NOTE, required = false) Integer page,
            @ToolParam(description = "每页条数，默认20，最大500", required = false) Integer limit) {
        Map<String, String> params = params();
        putIfNotNull(params, "keyword", keyword);
        putIfNotNull(params, "artist_id", artistId);
        putIfNotNull(params, "page", page != null ? page : 0);
        putIfNotNull(params, "limit", limit != null ? limit : 20);
        return executeGet("queryNeteaseArtistList", "/backend/artist/netease/advisor-artist/list", params);
    }

    @Tool(description = "添加网易艺人前的检查接口，校验艺人URL是否合法、是否已存在等。"
            + "当用户想在网易推歌中添加新艺人时，先调用此接口进行前置校验。"
            + "参数：artist_url（网易艺人URL，必填）")
    public String checkNeteaseArtist(
            @ToolParam(description = "网易艺人URL") String artistUrl) {
        Map<String, String> params = params();
        params.put("artist_url", artistUrl);
        return executeGet("checkNeteaseArtist", "/backend/artist/netease/advisor-artist/add-check", params);
    }

    @Tool(description = "添加网易艺人到推歌艺人库。当用户确认要添加某个网易艺人时使用。"
            + "参数：artist_id（网易艺人ID，必填，通过请求体传入）")
    public String addNeteaseArtist(
            @ToolParam(description = "网易艺人ID，字符串") String artistId) {
        Map<String, Object> body = new HashMap<>();
        body.put("artist_id", artistId);
        return executePost("addNeteaseArtist", "/backend/artist/netease/advisor-artist/add", body);
    }

    @Tool(description = "查询网易艺人信息详情，包括艺人名、粉丝数、歌曲数等基础信息。"
            + "当用户想查看某个网易艺人的详细信息时使用。"
            + "参数：artist_id（艺人ID，必填，路径参数）")
    public String getNeteaseArtistInfo(
            @ToolParam(description = "网易艺人ID，字符串") String artistId) {
        // @PathVariable 参数拼接到路径
        return executeGet("getNeteaseArtistInfo",
                "/backend/artist/netease/advisor-artist/detail/" + artistId + "/artist-info", params());
    }

    @Tool(description = "查询网易艺人曲目列表，支持按专辑名筛选和分页。"
            + "当用户想查看某个网易艺人有哪些歌曲时使用。"
            + "参数：artist_id（艺人ID，必填，路径参数）、album_name（专辑名，支持模糊匹配，可选）、"
            + "page（页码，默认0）、limit（每页条数，默认20，最大500）。"
            + "返回：分页列表。")
    public String getNeteaseArtistTrackList(
            @ToolParam(description = "网易艺人ID，字符串") String artistId,
            @ToolParam(description = "专辑名，支持模糊匹配，可选", required = false) String albumName,
            @ToolParam(description = "页码，默认0，" + BaseTdcTools.PAGE_ZERO_BASED_NOTE, required = false) Integer page,
            @ToolParam(description = "每页条数，默认20，最大500", required = false) Integer limit) {
        Map<String, String> params = params();
        putIfNotNull(params, "album_name", albumName);
        putIfNotNull(params, "page", page != null ? page : 0);
        putIfNotNull(params, "limit", limit != null ? limit : 20);
        // @PathVariable 参数拼接到路径
        return executeGet("getNeteaseArtistTrackList",
                "/backend/artist/netease/advisor-artist/detail/" + artistId + "/tracks", params);
    }

    @Tool(description = "查询网易歌曲趋势曲线数据，返回该歌曲随时间变化的趋势图数据。"
            + "当用户想查看某首歌在网易云的趋势曲线时使用。"
            + "参数：song_id（歌曲ID，必填，路径参数）")
    public String getNeteaseTrackTrend(
            @ToolParam(description = "网易歌曲ID") String songId) {
        // @PathVariable 参数拼接到路径
        return executeGet("getNeteaseTrackTrend",
                "/backend/artist/netease/advisor-artist/track-trend/" + songId, params());
    }

    // ==================== NeteaseTrackCompareController：网易版权歌曲比对接口 ====================

    @Tool(description = "查询网易版权歌曲比对数据，支持按歌曲名、专辑名、艺人名、ISRC、UPC、网易歌曲ID、DMH编码等多维度筛选，"
            + "并支持排序、汇总、版权归属等过滤。当用户想比对网易与DMH版权歌曲数据时使用。"
            + "参数：page_num/page_size（分页，可选）、start_date/end_date（日期范围，可选）、"
            + "track_name/album_name/artist_name（歌曲/专辑/艺人名，支持模糊匹配，可选）、isrc/upc（ISRC/UPC，可选）、"
            + "netease_track_id（网易歌曲ID，可选）、dmh_code（DMH编码，可选）、"
            + "is_only_wy_id（仅看有网易ID，可选）、is_only_dmh_code（仅看有DMH编码，可选）、"
            + "is_summary（是否汇总，可选）、cp_id/sub_cp_id（CP/子CP ID，可选）、track_own（版权归属，可选）、"
            + "sort_fields/sort_orders（排序字段与方向，可选）。返回：分页列表。")
    public String getNeteaseTrackCompareData(
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认20，最大500", required = false) Integer pageSize,
            @ToolParam(description = "起始日期，格式：yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式：yyyy-MM-dd，可选" + BaseTdcTools.DATE_RANGE_HALF_OPEN_NOTE, required = false) String endDate,
            @ToolParam(description = "歌曲名，支持模糊匹配，可选", required = false) String trackName,
            @ToolParam(description = "专辑名，支持模糊匹配，可选", required = false) String albumName,
            @ToolParam(description = "艺人名，支持模糊匹配，可选", required = false) String artistName,
            @ToolParam(description = "ISRC编码，可选", required = false) String isrc,
            @ToolParam(description = "UPC编码，可选", required = false) String upc,
            @ToolParam(description = "网易歌曲ID，可选", required = false) String neteaseTrackId,
            @ToolParam(description = "DMH编码，可选", required = false) String dmhCode,
            @ToolParam(description = "仅看有网易ID：1=是,0=否，可选", required = false) Integer isOnlyWyId,
            @ToolParam(description = "仅看有DMH编码：1=是,0=否，可选", required = false) Integer isOnlyDmhCode,
            @ToolParam(description = "是否汇总：1=是,0=否，可选", required = false) Integer isSummary,
            @ToolParam(description = "CP ID，可选", required = false) Integer cpId,
            @ToolParam(description = "子CP ID，可选", required = false) Integer subCpId,
            @ToolParam(description = "版权归属：1=自有/2=共享/0=代理，可选", required = false) Integer trackOwn,
            @ToolParam(description = "排序字段，可选，多个字段逗号分隔", required = false) String sortFields,
            @ToolParam(description = "排序方向：asc/desc，可选，多个方向逗号分隔", required = false) String sortOrders) {
        Map<String, String> params = params();
        putIfNotNull(params, "page_num", pageNum);
        putIfNotNull(params, "page_size", pageSize);
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        putIfNotNull(params, "track_name", trackName);
        putIfNotNull(params, "album_name", albumName);
        putIfNotNull(params, "artist_name", artistName);
        putIfNotNull(params, "isrc", isrc);
        putIfNotNull(params, "upc", upc);
        putIfNotNull(params, "netease_track_id", neteaseTrackId);
        putIfNotNull(params, "dmh_code", dmhCode);
        putIfNotNull(params, "is_only_wy_id", isOnlyWyId);
        putIfNotNull(params, "is_only_dmh_code", isOnlyDmhCode);
        putIfNotNull(params, "is_summary", isSummary);
        putIfNotNull(params, "cp_id", cpId);
        putIfNotNull(params, "sub_cp_id", subCpId);
        putIfNotNull(params, "track_own", trackOwn);
        putIfNotNull(params, "sort_fields", sortFields);
        putIfNotNull(params, "sort_orders", sortOrders);
        return executeGet("getNeteaseTrackCompareData", "/backend/lab-dmh-data/netease/track-data", params);
    }

    @Tool(description = "导出网易版权歌曲比对数据，按筛选条件生成可下载的比对结果。"
            + "当用户想批量导出网易与DMH版权歌曲比对数据时使用。"
            + "参数：start_date/end_date（日期范围，可选）、track_name/album_name/artist_name（歌曲/专辑/艺人名，支持模糊匹配，可选）、"
            + "isrc/upc（ISRC/UPC，可选）、netease_track_id（网易歌曲ID，可选）、dmh_code（DMH编码，可选）、"
            + "is_only_wy_id/is_only_dmh_code（仅看有网易ID/DMH编码，可选）、is_summary（是否汇总，可选）、"
            + "cp_id/sub_cp_id（CP/子CP ID，可选）、track_own（版权归属，可选）")
    public String exportNeteaseTrackCompare(
            @ToolParam(description = "起始日期，格式：yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式：yyyy-MM-dd，可选" + BaseTdcTools.DATE_RANGE_HALF_OPEN_NOTE, required = false) String endDate,
            @ToolParam(description = "歌曲名，支持模糊匹配，可选", required = false) String trackName,
            @ToolParam(description = "专辑名，支持模糊匹配，可选", required = false) String albumName,
            @ToolParam(description = "艺人名，支持模糊匹配，可选", required = false) String artistName,
            @ToolParam(description = "ISRC编码，可选", required = false) String isrc,
            @ToolParam(description = "UPC编码，可选", required = false) String upc,
            @ToolParam(description = "网易歌曲ID，可选", required = false) String neteaseTrackId,
            @ToolParam(description = "DMH编码，可选", required = false) String dmhCode,
            @ToolParam(description = "仅看有网易ID：1=是,0=否，可选", required = false) Integer isOnlyWyId,
            @ToolParam(description = "仅看有DMH编码：1=是,0=否，可选", required = false) Integer isOnlyDmhCode,
            @ToolParam(description = "是否汇总：1=是,0=否，可选", required = false) Integer isSummary,
            @ToolParam(description = "CP ID，可选", required = false) Integer cpId,
            @ToolParam(description = "子CP ID，可选", required = false) Integer subCpId,
            @ToolParam(description = "版权归属：1=自有/2=共享/0=代理，可选", required = false) Integer trackOwn) {
        Map<String, String> params = params();
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        putIfNotNull(params, "track_name", trackName);
        putIfNotNull(params, "album_name", albumName);
        putIfNotNull(params, "artist_name", artistName);
        putIfNotNull(params, "isrc", isrc);
        putIfNotNull(params, "upc", upc);
        putIfNotNull(params, "netease_track_id", neteaseTrackId);
        putIfNotNull(params, "dmh_code", dmhCode);
        putIfNotNull(params, "is_only_wy_id", isOnlyWyId);
        putIfNotNull(params, "is_only_dmh_code", isOnlyDmhCode);
        putIfNotNull(params, "is_summary", isSummary);
        putIfNotNull(params, "cp_id", cpId);
        putIfNotNull(params, "sub_cp_id", subCpId);
        putIfNotNull(params, "track_own", trackOwn);
        return executeGet("exportNeteaseTrackCompare", "/backend/lab-dmh-data/netease/export-track-data", params);
    }

    @Tool(description = "按歌曲名模糊搜索网易版权歌曲比对数据，返回匹配的歌曲列表。"
            + "当用户想通过歌名模糊查找网易版权歌曲时使用。"
            + "参数：name（歌曲名关键词，必填）")
    public String fuzzySearchNeteaseTrack(
            @ToolParam(description = "歌曲名关键词，支持模糊匹配") String name) {
        Map<String, String> params = params();
        params.put("name", name);
        return executeGet("fuzzySearchNeteaseTrack", "/backend/lab-dmh-data/netease/track-fuzzy-name", params);
    }

    @Tool(description = "按专辑名模糊搜索网易版权歌曲比对数据，返回匹配的专辑列表。"
            + "当用户想通过专辑名模糊查找网易版权歌曲时使用。"
            + "参数：name（专辑名关键词，必填）")
    public String fuzzySearchNeteaseAlbum(
            @ToolParam(description = "专辑名关键词，支持模糊匹配") String name) {
        Map<String, String> params = params();
        params.put("name", name);
        return executeGet("fuzzySearchNeteaseAlbum", "/backend/lab-dmh-data/netease/album-fuzzy-name", params);
    }

    @Tool(description = "按艺人名模糊搜索网易版权歌曲比对数据，返回匹配的艺人列表。"
            + "当用户想通过艺人名模糊查找网易版权歌曲时使用。"
            + "参数：name（艺人名关键词，必填）")
    public String fuzzySearchNeteaseArtist(
            @ToolParam(description = "艺人名关键词，支持模糊匹配") String name) {
        Map<String, String> params = params();
        params.put("name", name);
        return executeGet("fuzzySearchNeteaseArtist", "/backend/lab-dmh-data/netease/artist-fuzzy-name", params);
    }

    @Tool(description = "按ISRC编码模糊搜索网易版权歌曲比对数据，返回匹配的ISRC列表。"
            + "当用户想通过ISRC模糊查找网易版权歌曲时使用。"
            + "参数：name（ISRC关键词，必填）")
    public String fuzzySearchNeteaseIsrc(
            @ToolParam(description = "ISRC关键词，支持模糊匹配") String name) {
        Map<String, String> params = params();
        params.put("name", name);
        return executeGet("fuzzySearchNeteaseIsrc", "/backend/lab-dmh-data/netease/isrc-fuzzy", params);
    }

    @Tool(description = "按UPC编码模糊搜索网易版权歌曲比对数据，返回匹配的UPC列表。"
            + "当用户想通过UPC模糊查找网易版权歌曲时使用。"
            + "参数：name（UPC关键词，必填）")
    public String fuzzySearchNeteaseUpc(
            @ToolParam(description = "UPC关键词，支持模糊匹配") String name) {
        Map<String, String> params = params();
        params.put("name", name);
        return executeGet("fuzzySearchNeteaseUpc", "/backend/lab-dmh-data/netease/upc-fuzzy", params);
    }

    @Tool(description = "更新网易版权歌曲比对数据，修改比对结果中的字段。"
            + "当用户想纠正或补充网易版权歌曲比对数据时使用。"
            + "参数：通过请求体传入 UpdateTrackComVo 对象，包含待更新的比对字段")
    public String updateNeteaseTrackData(
            @ToolParam(description = "待更新的比对数据对象，包含网易歌曲ID、DMH编码等字段") Map<String, Object> updateTrackComVo) {
        return executePost("updateNeteaseTrackData", "/backend/lab-dmh-data/netease/update-track-data", updateTrackComVo);
    }

    @Tool(description = "检查TSID是否存在于网易版权歌曲比对数据中，返回存在性及关联信息。"
            + "当用户想确认某个TSID是否已纳入网易版权比对时使用。"
            + "参数：tsid（TSID，必填）")
    public String checkTsid(
            @ToolParam(description = "曲库 TSID（资产 ID），字符串") String tsid) {
        Map<String, String> params = params();
        params.put("tsid", tsid);
        return executeGet("checkTsid", "/backend/lab-dmh-data/netease/check-tsid", params);
    }

    // ==================== NeteasePlatformSearchController：网易平台搜索接口 ====================

    @Tool(description = "按歌曲名关键词在网易全量曲库中搜索（代理外部爬虫平台搜索）。"
            + "当用户想查某首歌在网易云全量曲库（而非推歌池）中的歌曲ID、专辑、艺人等信息时使用。"
            + "注意：与推歌池接口不同源；不分页、不排序，按爬虫返回顺序返回。"
            + "参数：track_name（歌曲名关键词，必填）。返回：歌曲列表（不分页）。")
    public String searchNeteasePlatform(
            @ToolParam(description = "歌曲名关键词") String trackName) {
        Map<String, String> params = params();
        params.put("track_name", trackName);
        return executeGet("searchNeteasePlatform", "/backend/netease/platform-search/search", params);
    }
}
