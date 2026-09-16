package com.aitdc.mcp.tool;

import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.client.TdcApiClient;
import com.aitdc.service.mcp.McpToolLogService;

/**
 * TME 雷达工具集。
 * 对应 center-data 后端 /center-data/backend/artist/tme-radar/* 系列接口，
 * 覆盖腾讯音乐艺人/歌曲的搜索、详情、推歌（音乐/视频/长尾）、歌曲榜单与画像、艺人画像、爬虫队列状态等查询能力。
 *
 * <p>URL 拼接规则：base-url 已含 /center-data 前缀（见 application-local.yml），
 * 工具方法路径用 /backend/artist/tme-radar/xxx 即可。</p>
 *
 * <p>参数名约定：Java 形参使用 camelCase（如 tmeId），
 * 放入 params Map 时使用 snake_case（如 tme_id），
 * 与 center-data Controller 的 @RequestParam(name=...) 完全一致。</p>
 *
 * @author ai-tdc
 * @date 2026-08-04
 */
@Component
public class TmeRadarTools extends BaseTdcTools {

    public TmeRadarTools(TdcApiClient tdcApiClient, McpToolLogService mcpToolLogService) {
        super(tdcApiClient, mcpToolLogService);
    }

    // ==================== 搜索与详情 ====================

    @Tool(description = "查询TME雷达搜索列表（艺人/歌曲/关键词默认搜索）。当用户想按关键词搜索腾讯音乐上的艺人或歌曲时使用。"
            + "参数：type（搜索类型：search=默认搜索，artist=仅艺人，track=仅歌曲，可选，默认search）、"
            + "keyword（搜索关键词，必填，如艺人名/歌曲名）")
    public String list(
            @ToolParam(description = "搜索类型：search=默认搜索，artist=仅艺人，track=仅歌曲", required = false) String type,
            @ToolParam(description = "搜索关键词，如艺人名/歌曲名") String keyword) {
        Map<String, String> params = params();
        putIfNotNull(params, "type", type);
        params.put("keyword", keyword);
        return executeGet("list", "/backend/artist/tme-radar/list", params);
    }

    @Tool(description = "查询TME雷达艺人详情，根据 type 切换不同子模块（总览/粉丝画像/歌曲列表）。"
            + "当用户想看某艺人在腾讯音乐的详细数据时使用。"
            + "参数：type（详情子模块：summary=艺人总览，fans=粉丝/热度画像，track=歌曲列表）、"
            + "third_id（第三方艺人ID，必填）、date（查询日期yyyy-MM-dd，可选）、time_interval（时间区间天数，默认90）")
    public String detail(
            @ToolParam(description = "详情子模块：summary=艺人总览，fans=粉丝/热度画像，track=歌曲列表") String type,
            @ToolParam(description = "第三方艺人ID") String thirdId,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date,
            @ToolParam(description = "时间区间天数，默认90", required = false) Integer timeInterval) {
        Map<String, String> params = params();
        params.put("type", type);
        params.put("third_id", thirdId);
        putIfNotNull(params, "date", date);
        putIfNotNull(params, "time_interval", timeInterval);
        return executeGet("detail", "/backend/artist/tme-radar/detail", params);
    }

    @Tool(description = "查询TME雷达歌曲详情多维度数据，根据 tab 切换不同子模块。"
            + "当用户想从多维度（基础信息/数据分析/听众画像/推歌）查看某首歌在腾讯音乐的详细数据时使用。"
            + "参数：tab（详情页签，必填：basic=基础信息，data_analysis=数据分析，user_profile=听众画像，promotion=推歌）、"
            + "tme_id（TME歌曲ID，必填）、"
            + "time_dimension（时间维度：日维度=day/小时=hour/分钟，默认日维度）、sub_tab（子页签：music=音乐推/video=视频号/longtail=长尾，仅推歌模块有效）、"
            + "date（查询日期yyyy-MM-dd，可选）、time_interval（时间区间天数，默认7）、"
            + "platform（平台：tme/qq/kg，默认tme）、cycle（周期：day=日/hour=小时，默认day）")
    public String songDetail(
            @ToolParam(description = "详情页签：basic=基础信息，data_analysis=数据分析，user_profile=听众画像，promotion=推歌") String tab,
            @ToolParam(description = "TME歌曲ID") String tmeId,
            @ToolParam(description = "时间维度：日维度=day/小时=hour/分钟，默认日维度", required = false) String timeDimension,
            @ToolParam(description = "子页签：music=音乐推/video=视频号/longtail=长尾，仅推歌模块有效", required = false) String subTab,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date,
            @ToolParam(description = "时间区间天数，默认7", required = false) Integer timeInterval,
            @ToolParam(description = "平台：tme/qq/kg，默认tme", required = false) String platform,
            @ToolParam(description = "周期：day=日/hour=小时，默认day", required = false) String cycle) {
        Map<String, String> params = params();
        params.put("tab", tab);
        params.put("tme_id", tmeId);
        putIfNotNull(params, "time_dimension", timeDimension);
        putIfNotNull(params, "sub_tab", subTab);
        putIfNotNull(params, "date", date);
        putIfNotNull(params, "time_interval", timeInterval);
        putIfNotNull(params, "platform", platform);
        putIfNotNull(params, "cycle", cycle);
        return executeGet("songDetail", "/backend/artist/tme-radar/song-detail", params);
    }

    // ==================== 推歌-音乐 ====================

    @Tool(description = "查询TME雷达推歌音乐元数据，返回推歌模块的基础信息（如标题、统计口径等）。"
            + "当用户想查看推歌模块的音乐基础元数据时使用。"
            + "参数：tme_id（TME歌曲ID，必填）、date（查询日期yyyy-MM-dd，可选）、"
            + "platform（平台：tme/qq/kg，默认tme）、cycle（周期：day=日/hour=小时，默认day）")
    public String songPromotionMusicMeta(
            @ToolParam(description = "TME歌曲ID") String tmeId,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date,
            @ToolParam(description = "平台：tme/qq/kg，默认tme", required = false) String platform,
            @ToolParam(description = "周期：day=日/hour=小时，默认day", required = false) String cycle) {
        Map<String, String> params = params();
        params.put("tme_id", tmeId);
        putIfNotNull(params, "date", date);
        putIfNotNull(params, "platform", platform);
        putIfNotNull(params, "cycle", cycle);
        return executeGet("songPromotionMusicMeta", "/backend/artist/tme-radar/song-promotion-music-meta", params);
    }

    @Tool(description = "查询TME雷达推歌音乐趋势数据，返回按日期排列的播放量等趋势序列。"
            + "当用户想看推歌音乐的播放趋势变化时使用。"
            + "参数：tme_id（TME歌曲ID，必填）、date（查询日期yyyy-MM-dd，可选）、"
            + "time_interval（时间区间天数，默认7）、platform（平台：tme/qq/kg，默认tme）、cycle（周期：day=日/hour=小时，默认day）")
    public String songPromotionMusicTrend(
            @ToolParam(description = "TME歌曲ID") String tmeId,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date,
            @ToolParam(description = "时间区间天数，默认7", required = false) Integer timeInterval,
            @ToolParam(description = "平台：tme/qq/kg，默认tme", required = false) String platform,
            @ToolParam(description = "周期：day=日/hour=小时，默认day", required = false) String cycle) {
        Map<String, String> params = params();
        params.put("tme_id", tmeId);
        putIfNotNull(params, "date", date);
        putIfNotNull(params, "time_interval", timeInterval);
        putIfNotNull(params, "platform", platform);
        putIfNotNull(params, "cycle", cycle);
        return executeGet("songPromotionMusicTrend", "/backend/artist/tme-radar/song-promotion-music-trend", params);
    }

    @Tool(description = "查询TME雷达推歌音乐总览数据，返回推歌模块的综合概览指标。"
            + "当用户想查看推歌音乐的总体数据概况时使用。"
            + "参数：tme_id（TME歌曲ID，必填）、date（查询日期yyyy-MM-dd，可选）、platform（平台：tme/qq/kg，默认tme）")
    public String songPromotionMusicOverview(
            @ToolParam(description = "TME歌曲ID") String tmeId,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date,
            @ToolParam(description = "平台：tme/qq/kg，默认tme", required = false) String platform) {
        Map<String, String> params = params();
        params.put("tme_id", tmeId);
        putIfNotNull(params, "date", date);
        putIfNotNull(params, "platform", platform);
        return executeGet("songPromotionMusicOverview", "/backend/artist/tme-radar/song-promotion-music-overview", params);
    }

    // ==================== 推歌-视频 ====================

    @Tool(description = "查询TME雷达推歌视频趋势数据，返回视频相关的播放/互动趋势序列。"
            + "当用户想看推歌视频的趋势变化时使用。"
            + "参数：tme_id（TME歌曲ID，必填）、date（查询日期yyyy-MM-dd，可选）、time_interval（时间区间天数，默认7）")
    public String songPromotionVideoTrend(
            @ToolParam(description = "TME歌曲ID") String tmeId,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date,
            @ToolParam(description = "时间区间天数，默认7", required = false) Integer timeInterval) {
        Map<String, String> params = params();
        params.put("tme_id", tmeId);
        putIfNotNull(params, "date", date);
        putIfNotNull(params, "time_interval", timeInterval);
        return executeGet("songPromotionVideoTrend", "/backend/artist/tme-radar/song-promotion-video-trend", params);
    }

    @Tool(description = "查询TME雷达推歌视频Top列表，返回与歌曲关联的最热门视频。"
            + "当用户想看推歌效果最好的Top视频时使用。"
            + "参数：tme_id（TME歌曲ID，必填）、date（查询日期yyyy-MM-dd，可选）")
    public String songPromotionVideoTopVideos(
            @ToolParam(description = "TME歌曲ID") String tmeId,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date) {
        Map<String, String> params = params();
        params.put("tme_id", tmeId);
        putIfNotNull(params, "date", date);
        return executeGet("songPromotionVideoTopVideos", "/backend/artist/tme-radar/song-promotion-video-top-videos", params);
    }

    @Tool(description = "查询TME雷达推歌Top视频的趋势数据，返回指定视频的播放/互动趋势序列。"
            + "当用户想看某个Top视频的详细趋势变化时使用。"
            + "参数：video_id（视频ID，必填）、date（查询日期yyyy-MM-dd，可选）、time_interval（时间区间天数，默认7）")
    public String songPromotionVideoTopVideoTrend(
            @ToolParam(description = "视频ID") String videoId,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date,
            @ToolParam(description = "时间区间天数，默认7", required = false) Integer timeInterval) {
        Map<String, String> params = params();
        params.put("video_id", videoId);
        putIfNotNull(params, "date", date);
        putIfNotNull(params, "time_interval", timeInterval);
        return executeGet("songPromotionVideoTopVideoTrend", "/backend/artist/tme-radar/song-promotion-video-top-video-trend", params);
    }

    // ==================== 推歌-长尾 ====================

    @Tool(description = "查询TME雷达推歌长尾元数据，返回长尾模块的基础信息。"
            + "当用户想查看推歌长尾效应的元数据时使用。"
            + "参数：tme_id（TME歌曲ID，必填）、date（查询日期yyyy-MM-dd，可选）")
    public String songPromotionLongtailMeta(
            @ToolParam(description = "TME歌曲ID") String tmeId,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date) {
        Map<String, String> params = params();
        params.put("tme_id", tmeId);
        putIfNotNull(params, "date", date);
        return executeGet("songPromotionLongtailMeta", "/backend/artist/tme-radar/song-promotion-longtail-meta", params);
    }

    @Tool(description = "查询TME雷达推歌长尾趋势数据，返回长尾播放/互动趋势序列。"
            + "当用户想看推歌长尾效应的趋势变化时使用。"
            + "参数：tme_id（TME歌曲ID，必填）、date（查询日期yyyy-MM-dd，可选）、time_interval（时间区间天数，默认7）")
    public String songPromotionLongtailTrend(
            @ToolParam(description = "TME歌曲ID") String tmeId,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date,
            @ToolParam(description = "时间区间天数，默认7", required = false) Integer timeInterval) {
        Map<String, String> params = params();
        params.put("tme_id", tmeId);
        putIfNotNull(params, "date", date);
        putIfNotNull(params, "time_interval", timeInterval);
        return executeGet("songPromotionLongtailTrend", "/backend/artist/tme-radar/song-promotion-longtail-trend", params);
    }

    // ==================== 歌曲基础信息与榜单 ====================

    @Tool(description = "查询TME雷达歌曲基本信息，包括歌曲名、艺人、专辑等。"
            + "当用户想查看某首歌在腾讯音乐的基础信息时使用。参数：tme_id（TME歌曲ID，必填）")
    public String songBasicInfo(
            @ToolParam(description = "TME歌曲ID") String tmeId) {
        Map<String, String> params = params();
        params.put("tme_id", tmeId);
        return executeGet("songBasicInfo", "/backend/artist/tme-radar/song-basic-info", params);
    }

    @Tool(description = "查询TME雷达歌曲上榜记录，返回该歌在腾讯音乐各榜单的上榜历史。"
            + "当用户想知道某首歌上了哪些榜、排名多少时使用。"
            + "参数：tme_id（TME歌曲ID，必填）、date（查询日期yyyy-MM-dd，可选）")
    public String songChartRecords(
            @ToolParam(description = "TME歌曲ID") String tmeId,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date) {
        Map<String, String> params = params();
        params.put("tme_id", tmeId);
        putIfNotNull(params, "date", date);
        return executeGet("songChartRecords", "/backend/artist/tme-radar/song-chart-records", params);
    }

    @Tool(description = "查询TME雷达歌曲热度统计，返回该歌的热度指标及变化。"
            + "当用户想了解某首歌的热度表现时使用。"
            + "参数：tme_id（TME歌曲ID，必填）、date（查询日期yyyy-MM-dd，可选）")
    public String songHeatStats(
            @ToolParam(description = "TME歌曲ID") String tmeId,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date) {
        Map<String, String> params = params();
        params.put("tme_id", tmeId);
        putIfNotNull(params, "date", date);
        return executeGet("songHeatStats", "/backend/artist/tme-radar/song-heat-stats", params);
    }

    @Tool(description = "查询TME雷达歌曲快速统计，返回该歌的核心指标速览（含播放、榜单等汇总信息）。"
            + "当用户想快速了解某首歌的整体数据表现时使用。"
            + "参数：tme_id（TME歌曲ID，必填）、date（查询日期yyyy-MM-dd，可选）")
    public String songQuickStats(
            @ToolParam(description = "TME歌曲ID") String tmeId,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date) {
        Map<String, String> params = params();
        params.put("tme_id", tmeId);
        putIfNotNull(params, "date", date);
        return executeGet("songQuickStats", "/backend/artist/tme-radar/song-quick-stats", params);
    }

    @Tool(description = "查询TME雷达歌曲趋势数据，返回按日期排列的播放/热度趋势序列。"
            + "当用户想看某首歌的趋势变化时使用。"
            + "参数：tme_id（TME歌曲ID，必填）、date（查询日期yyyy-MM-dd，可选）")
    public String songTrendData(
            @ToolParam(description = "TME歌曲ID") String tmeId,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date) {
        Map<String, String> params = params();
        params.put("tme_id", tmeId);
        putIfNotNull(params, "date", date);
        return executeGet("songTrendData", "/backend/artist/tme-radar/song-trend-data", params);
    }

    @Tool(description = "查询TME雷达歌曲平台趋势，返回该歌在各平台的播放趋势序列。"
            + "当用户想看某首歌在不同平台的趋势变化时使用。"
            + "参数：tme_id（TME歌曲ID，必填）、date（查询日期yyyy-MM-dd，可选）、time_interval（时间区间天数，默认7）")
    public String songPlatformTrend(
            @ToolParam(description = "TME歌曲ID") String tmeId,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date,
            @ToolParam(description = "时间区间天数，默认7", required = false) Integer timeInterval) {
        Map<String, String> params = params();
        params.put("tme_id", tmeId);
        putIfNotNull(params, "date", date);
        putIfNotNull(params, "time_interval", timeInterval);
        return executeGet("songPlatformTrend", "/backend/artist/tme-radar/song-platform-trend", params);
    }

    @Tool(description = "查询TME雷达歌曲排名趋势，返回该歌在各榜单的排名变化序列。"
            + "当用户想看某首歌的排名变化趋势时使用。"
            + "参数：tme_id（TME歌曲ID，必填）、date（查询日期yyyy-MM-dd，可选）、time_interval（时间区间天数，默认7）")
    public String songRankTrend(
            @ToolParam(description = "TME歌曲ID") String tmeId,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date,
            @ToolParam(description = "时间区间天数，默认7", required = false) Integer timeInterval) {
        Map<String, String> params = params();
        params.put("tme_id", tmeId);
        putIfNotNull(params, "date", date);
        putIfNotNull(params, "time_interval", timeInterval);
        return executeGet("songRankTrend", "/backend/artist/tme-radar/song-rank-trend", params);
    }

    @Tool(description = "查询TME雷达歌曲播放来源分布，返回各播放来源（如推荐/搜索/歌单等）的占比。"
            + "当用户想知道某首歌的播放量来自哪些渠道时使用。"
            + "参数：tme_id（TME歌曲ID，必填）、time_interval（时间区间天数，默认7）")
    public String songPlaySource(
            @ToolParam(description = "TME歌曲ID") String tmeId,
            @ToolParam(description = "时间区间天数，默认7", required = false) Integer timeInterval) {
        Map<String, String> params = params();
        params.put("tme_id", tmeId);
        putIfNotNull(params, "time_interval", timeInterval);
        return executeGet("songPlaySource", "/backend/artist/tme-radar/song-play-source", params);
    }

    // ==================== 歌曲画像（性别/年龄/学历/职业/地区/城市） ====================

    @Tool(description = "查询TME雷达歌曲性别画像，返回该歌听众的性别分布。"
            + "当用户想了解某首歌的听众性别构成时使用。"
            + "参数：tme_id（TME歌曲ID，必填）、date（查询日期yyyy-MM-dd，可选）、time_interval（时间区间天数，默认7）")
    public String songProfileGender(
            @ToolParam(description = "TME歌曲ID") String tmeId,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date,
            @ToolParam(description = "时间区间天数，默认7", required = false) Integer timeInterval) {
        Map<String, String> params = params();
        params.put("tme_id", tmeId);
        putIfNotNull(params, "date", date);
        putIfNotNull(params, "time_interval", timeInterval);
        return executeGet("songProfileGender", "/backend/artist/tme-radar/song-profile-gender", params);
    }

    @Tool(description = "查询TME雷达歌曲年龄画像，返回该歌听众的年龄段分布。"
            + "当用户想了解某首歌的听众年龄构成时使用。"
            + "参数：tme_id（TME歌曲ID，必填）、date（查询日期yyyy-MM-dd，可选）、time_interval（时间区间天数，默认7）")
    public String songProfileAge(
            @ToolParam(description = "TME歌曲ID") String tmeId,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date,
            @ToolParam(description = "时间区间天数，默认7", required = false) Integer timeInterval) {
        Map<String, String> params = params();
        params.put("tme_id", tmeId);
        putIfNotNull(params, "date", date);
        putIfNotNull(params, "time_interval", timeInterval);
        return executeGet("songProfileAge", "/backend/artist/tme-radar/song-profile-age", params);
    }

    @Tool(description = "查询TME雷达歌曲学历画像，返回该歌听众的学历分布。"
            + "当用户想了解某首歌的听众学历构成时使用。"
            + "参数：tme_id（TME歌曲ID，必填）、date（查询日期yyyy-MM-dd，可选）、time_interval（时间区间天数，默认7）")
    public String songProfileEducation(
            @ToolParam(description = "TME歌曲ID") String tmeId,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date,
            @ToolParam(description = "时间区间天数，默认7", required = false) Integer timeInterval) {
        Map<String, String> params = params();
        params.put("tme_id", tmeId);
        putIfNotNull(params, "date", date);
        putIfNotNull(params, "time_interval", timeInterval);
        return executeGet("songProfileEducation", "/backend/artist/tme-radar/song-profile-education", params);
    }

    @Tool(description = "查询TME雷达歌曲职业画像，返回该歌听众的职业分布。"
            + "当用户想了解某首歌的听众职业构成时使用。"
            + "参数：tme_id（TME歌曲ID，必填）、date（查询日期yyyy-MM-dd，可选）、time_interval（时间区间天数，默认7）")
    public String songProfileOccupation(
            @ToolParam(description = "TME歌曲ID") String tmeId,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date,
            @ToolParam(description = "时间区间天数，默认7", required = false) Integer timeInterval) {
        Map<String, String> params = params();
        params.put("tme_id", tmeId);
        putIfNotNull(params, "date", date);
        putIfNotNull(params, "time_interval", timeInterval);
        return executeGet("songProfileOccupation", "/backend/artist/tme-radar/song-profile-occupation", params);
    }

    @Tool(description = "查询TME雷达歌曲地区画像，返回该歌听众的省级行政区分布。"
            + "当用户想了解某首歌的听众地区构成时使用。"
            + "参数：tme_id（TME歌曲ID，必填）、date（查询日期yyyy-MM-dd，可选）、time_interval（时间区间天数，默认7）")
    public String songProfileRegion(
            @ToolParam(description = "TME歌曲ID") String tmeId,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date,
            @ToolParam(description = "时间区间天数，默认7", required = false) Integer timeInterval) {
        Map<String, String> params = params();
        params.put("tme_id", tmeId);
        putIfNotNull(params, "date", date);
        putIfNotNull(params, "time_interval", timeInterval);
        return executeGet("songProfileRegion", "/backend/artist/tme-radar/song-profile-region", params);
    }

    @Tool(description = "查询TME雷达歌曲城市画像，返回该歌听众的城市分布。"
            + "当用户想了解某首歌的听众城市构成时使用。"
            + "参数：tme_id（TME歌曲ID，必填）、date（查询日期yyyy-MM-dd，可选）、time_interval（时间区间天数，默认7）")
    public String songProfileCity(
            @ToolParam(description = "TME歌曲ID") String tmeId,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date,
            @ToolParam(description = "时间区间天数，默认7", required = false) Integer timeInterval) {
        Map<String, String> params = params();
        params.put("tme_id", tmeId);
        putIfNotNull(params, "date", date);
        putIfNotNull(params, "time_interval", timeInterval);
        return executeGet("songProfileCity", "/backend/artist/tme-radar/song-profile-city", params);
    }

    // ==================== 艺人画像（性别/年龄/学历/职业/地区/城市） ====================

    @Tool(description = "查询TME雷达艺人性别画像，返回该艺人听众的性别分布。"
            + "当用户想了解某艺人的听众性别构成时使用。"
            + "参数：third_id（第三方艺人ID，必填）、date（查询日期yyyy-MM-dd，可选）、time_interval（时间区间天数，默认90）")
    public String artistProfileGender(
            @ToolParam(description = "第三方艺人ID") String thirdId,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date,
            @ToolParam(description = "时间区间天数，默认90", required = false) Integer timeInterval) {
        Map<String, String> params = params();
        params.put("third_id", thirdId);
        putIfNotNull(params, "date", date);
        putIfNotNull(params, "time_interval", timeInterval);
        return executeGet("artistProfileGender", "/backend/artist/tme-radar/artist-profile-gender", params);
    }

    @Tool(description = "查询TME雷达艺人年龄画像，返回该艺人听众的年龄段分布。"
            + "当用户想了解某艺人的听众年龄构成时使用。"
            + "参数：third_id（第三方艺人ID，必填）、date（查询日期yyyy-MM-dd，可选）、time_interval（时间区间天数，默认90）")
    public String artistProfileAge(
            @ToolParam(description = "第三方艺人ID") String thirdId,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date,
            @ToolParam(description = "时间区间天数，默认90", required = false) Integer timeInterval) {
        Map<String, String> params = params();
        params.put("third_id", thirdId);
        putIfNotNull(params, "date", date);
        putIfNotNull(params, "time_interval", timeInterval);
        return executeGet("artistProfileAge", "/backend/artist/tme-radar/artist-profile-age", params);
    }

    @Tool(description = "查询TME雷达艺人学历画像，返回该艺人听众的学历分布。"
            + "当用户想了解某艺人的听众学历构成时使用。"
            + "参数：third_id（第三方艺人ID，必填）、date（查询日期yyyy-MM-dd，可选）、time_interval（时间区间天数，默认90）")
    public String artistProfileEducation(
            @ToolParam(description = "第三方艺人ID") String thirdId,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date,
            @ToolParam(description = "时间区间天数，默认90", required = false) Integer timeInterval) {
        Map<String, String> params = params();
        params.put("third_id", thirdId);
        putIfNotNull(params, "date", date);
        putIfNotNull(params, "time_interval", timeInterval);
        return executeGet("artistProfileEducation", "/backend/artist/tme-radar/artist-profile-education", params);
    }

    @Tool(description = "查询TME雷达艺人职业画像，返回该艺人听众的职业分布。"
            + "当用户想了解某艺人的听众职业构成时使用。"
            + "参数：third_id（第三方艺人ID，必填）、date（查询日期yyyy-MM-dd，可选）、time_interval（时间区间天数，默认90）")
    public String artistProfileOccupation(
            @ToolParam(description = "第三方艺人ID") String thirdId,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date,
            @ToolParam(description = "时间区间天数，默认90", required = false) Integer timeInterval) {
        Map<String, String> params = params();
        params.put("third_id", thirdId);
        putIfNotNull(params, "date", date);
        putIfNotNull(params, "time_interval", timeInterval);
        return executeGet("artistProfileOccupation", "/backend/artist/tme-radar/artist-profile-occupation", params);
    }

    @Tool(description = "查询TME雷达艺人地区画像，返回该艺人听众的省级行政区分布。"
            + "当用户想了解某艺人的听众地区构成时使用。"
            + "参数：third_id（第三方艺人ID，必填）、date（查询日期yyyy-MM-dd，可选）、time_interval（时间区间天数，默认90）")
    public String artistProfileRegion(
            @ToolParam(description = "第三方艺人ID") String thirdId,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date,
            @ToolParam(description = "时间区间天数，默认90", required = false) Integer timeInterval) {
        Map<String, String> params = params();
        params.put("third_id", thirdId);
        putIfNotNull(params, "date", date);
        putIfNotNull(params, "time_interval", timeInterval);
        return executeGet("artistProfileRegion", "/backend/artist/tme-radar/artist-profile-region", params);
    }

    @Tool(description = "查询TME雷达艺人城市画像，返回该艺人听众的城市分布。"
            + "当用户想了解某艺人的听众城市构成时使用。"
            + "参数：third_id（第三方艺人ID，必填）、date（查询日期yyyy-MM-dd，可选）、time_interval（时间区间天数，默认90）")
    public String artistProfileCity(
            @ToolParam(description = "第三方艺人ID") String thirdId,
            @ToolParam(description = "查询日期，格式yyyy-MM-dd，可选", required = false) String date,
            @ToolParam(description = "时间区间天数，默认90", required = false) Integer timeInterval) {
        Map<String, String> params = params();
        params.put("third_id", thirdId);
        putIfNotNull(params, "date", date);
        putIfNotNull(params, "time_interval", timeInterval);
        return executeGet("artistProfileCity", "/backend/artist/tme-radar/artist-profile-city", params);
    }

    // ==================== 爬虫队列状态 ====================

    @Tool(description = "查询TME雷达爬虫队列状态，返回当前用户的爬取任务等待/执行/完成数量及每日配额使用情况。"
            + "当用户想了解TME雷达数据爬取进度或配额剩余时使用。无需传入任何参数。")
    public String queueStatus() {
        return executeGet("queueStatus", "/backend/artist/tme-radar/queue-status", params());
    }
}
