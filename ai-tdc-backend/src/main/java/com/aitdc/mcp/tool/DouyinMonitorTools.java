package com.aitdc.mcp.tool;

import java.util.HashMap;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.client.TdcApiClient;
import com.aitdc.service.mcp.McpToolLogService;

/**
 * 抖音监控工具集。
 * 对应 center-data 后端 4 个抖音相关 Controller：
 * <ul>
 *   <li>DouyinMonitorController：/center-data/backend/douyin/monitor/* 抖音视频监控</li>
 *   <li>DouyinDistributionController：/center-data/backend/lab/douyin/distribution/* 抖音分发</li>
 *   <li>DouyinExclusionRuleController：/center-data/backend/lab/douyin/exclusion-rules/* 排除规则</li>
 *   <li>DouyinTrackMappingController：/center-data/backend/lab/douyin/track-mapping/* 抖音映射</li>
 * </ul>
 *
 * <p>URL 拼接规则：base-url 已含 /center-data 前缀（见 application-local.yml），
 * 工具方法路径用 /backend/xxx 即可。</p>
 *
 * <p>参数名约定：Java 形参使用 camelCase（如 ownerId），
 * 放入 params Map 时使用 snake_case（如 owner_id），
 * 与 center-data Controller 的 @RequestParam(name=...) 完全一致。</p>
 *
 * @author ai-tdc
 * @date 2026-08-04
 */
@Component
public class DouyinMonitorTools extends BaseTdcTools {

    public DouyinMonitorTools(TdcApiClient tdcApiClient, McpToolLogService mcpToolLogService) {
        super(tdcApiClient, mcpToolLogService);
    }

    // ==================== 抖音监控（DouyinMonitorController） ====================

    @Tool(description = "查询抖音监控视频列表，支持按状态、达人、时间、点赞数等筛选。当用户想查看抖音监控视频时使用。"
            + "参数：page（页码，默认1）、page_size（每页条数，默认40）、status（监控状态：1=监控中,3=视频异常,0=已结束，可选）、"
            + "owner_id（监控负责人ID，TDC 系统用户 ID，可选）、start_time/end_time（时间范围，闭区间，格式 yyyy-MM-dd HH:mm:ss，可选）、"
            + "like_count（最低点赞数，可选）、is_rising（是否飙升：1=是,0=否，可选）、"
            + "sort_fields/sort_orders（排序字段和方向，可选）。返回：分页列表。")
    public String listVideos(
            @ToolParam(description = "页码，默认1", required = false) Integer page,
            @ToolParam(description = "每页条数，默认40，最大500", required = false) Integer pageSize,
            @ToolParam(description = "监控状态：1=监控中,3=视频异常,0=已结束，可选", required = false) Integer status,
            @ToolParam(description = "监控负责人（TDC 系统用户 ID，数字），可选", required = false) Integer ownerId,
            @ToolParam(description = "起始时间，格式 yyyy-MM-dd HH:mm:ss，可选", required = false) String startTime,
            @ToolParam(description = "结束时间，格式 yyyy-MM-dd HH:mm:ss，闭区间，可选", required = false) String endTime,
            @ToolParam(description = "最低点赞数，可选", required = false) Integer likeCount,
            @ToolParam(description = "是否飙升：1=是,0=否，可选", required = false) Integer isRising,
            @ToolParam(description = "排序字段，可选", required = false) String sortFields,
            @ToolParam(description = "排序方向：asc/desc，可选", required = false) String sortOrders) {
        Map<String, String> params = params();
        // 分页参数带默认值兜底，避免后端缺失分页参数
        putIfNotNull(params, "page", page != null ? page : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 40);
        putIfNotNull(params, "status", status);
        putIfNotNull(params, "owner_id", ownerId);
        putIfNotNull(params, "start_time", startTime);
        putIfNotNull(params, "end_time", endTime);
        putIfNotNull(params, "like_count", likeCount);
        putIfNotNull(params, "is_rising", isRising);
        putIfNotNull(params, "sort_fields", sortFields);
        putIfNotNull(params, "sort_orders", sortOrders);
        return executeGet("listVideos", "/backend/douyin/monitor/videos", params);
    }

    @Tool(description = "查询抖音监控管理页视频列表（精简版分页）。当用户想看监控管理后台的视频列表时使用。"
            + "参数：page（页码，默认1）、page_size（每页条数，默认40）")
    public String manageVideos(
            @ToolParam(description = "页码，默认1", required = false) Integer page,
            @ToolParam(description = "每页条数，默认40，最大500", required = false) Integer pageSize) {
        Map<String, String> params = params();
        putIfNotNull(params, "page", page != null ? page : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 40);
        return executeGet("manageVideos", "/backend/douyin/monitor/mgt/videos", params);
    }

    @Tool(description = "查询抖音监控统计概览数据，返回总视频数、监控中、飙升等状态汇总。"
            + "当用户想看抖音监控的整体概况时使用。无需传入任何参数。")
    public String getStatistics() {
        return executeGet("getStatistics", "/backend/douyin/monitor/statistics", params());
    }

    @Tool(description = "添加抖音监控视频。当用户想把某个抖音视频加入监控时使用。"
            + "后端按 AddMonitorRequest 接收 JSON，字段为 video_id/title/author_name/publish_time/duration/owner_id/"
            + "current_owner_id/description/notify_type/notify_time_type/increment_thresholds/total_thresholds/"
            + "monitor_begin_time/monitor_end_time（snake_case，均可选）。当前工具仅透传 url/owner_id/备注三个参数，"
            + "其中备注写入 description 字段，owner_id 写入 owner_id 字段，url 后端 AddMonitorRequest 未定义字段、无法直接用于建单。")
    public String addMonitor(
            @ToolParam(description = "抖音视频URL，必填；注意后端 AddMonitorRequest 无 url 字段，仅作为透传", required = true) String url,
            @ToolParam(description = "监控负责人（TDC 系统用户 ID，数字），对应后端 owner_id，可选", required = false) Integer ownerId,
            @ToolParam(description = "监控备注/描述，写入后端 description 字段，可选", required = false) String remark) {
        Map<String, Object> body = new HashMap<>();
        body.put("url", url);
        if (ownerId != null) {
            body.put("owner_id", ownerId);
        }
        if (remark != null) {
            body.put("description", remark);
        }
        return executePost("addMonitor", "/backend/douyin/monitor/add", body);
    }

    @Tool(description = "查询抖音监控视频详情，返回视频基础信息、监控状态、互动数据等。"
            + "当用户想看某个抖音监控视频的详细信息时使用。"
            + "参数：id（视频ID，必填，拼接为路径变量）、owner_id（监控负责人ID，TDC 系统用户 ID，可选）")
    public String getVideoDetail(
            @ToolParam(description = "抖音视频ID（数字），拼接为路径变量 /videos/{id}") Integer id,
            @ToolParam(description = "监控负责人（TDC 系统用户 ID，数字），可选", required = false) Integer ownerId) {
        Map<String, String> params = params();
        putIfNotNull(params, "owner_id", ownerId);
        // @PathVariable 参数拼接到路径
        return executeGet("getVideoDetail", "/backend/douyin/monitor/videos/" + id, params);
    }

    @Tool(description = "查询抖音监控管理页详情，返回视频监控状态、趋势等管理视角的详细数据。"
            + "当用户在管理后台查看某视频监控详情时使用。"
            + "参数：id（视频ID，必填，拼接为路径变量）、owner_id（监控负责人ID，TDC 系统用户 ID，必填）")
    public String getMonitorDetail(
            @ToolParam(description = "抖音视频ID（数字），拼接为路径变量 /mgt/detail/{id}") Integer id,
            @ToolParam(description = "监控负责人（TDC 系统用户 ID，数字），必填") Integer ownerId) {
        Map<String, String> params = params();
        params.put("owner_id", String.valueOf(ownerId));
        // @PathVariable 参数拼接到路径
        return executeGet("getMonitorDetail", "/backend/douyin/monitor/mgt/detail/" + id, params);
    }

    @Tool(description = "更新抖音监控视频信息。当用户想修改已监控视频的配置时使用。"
            + "后端同样按 AddMonitorRequest 接收 JSON（字段见 addMonitor），更新按 video_id 定位记录。"
            + "当前工具透传 id/url/owner_id/备注，其中 id 写入 body 的 video_id 字段，备注写入 description 字段，"
            + "owner_id 写入 owner_id 字段，url 后端 AddMonitorRequest 未定义字段。")
    public String updateVideo(
            @ToolParam(description = "视频ID，写入 body 的 video_id 字段，必填") Integer id,
            @ToolParam(description = "抖音视频URL，可选；注意后端 AddMonitorRequest 无 url 字段", required = false) String url,
            @ToolParam(description = "监控负责人（TDC 系统用户 ID，数字），对应后端 owner_id，可选", required = false) Integer ownerId,
            @ToolParam(description = "监控备注/描述，写入后端 description 字段，可选", required = false) String remark) {
        Map<String, Object> body = new HashMap<>();
        body.put("video_id", id);
        if (url != null) {
            body.put("url", url);
        }
        if (ownerId != null) {
            body.put("owner_id", ownerId);
        }
        if (remark != null) {
            body.put("description", remark);
        }
        return executePut("updateVideo", "/backend/douyin/monitor/videos/update", body);
    }

    @Tool(description = "查询抖音监控视频的趋势数据，返回按时间排列的播放/点赞/评论等趋势序列。"
            + "当用户想看某监控视频的趋势变化时使用。"
            + "参数：video_id（视频ID，必填，拼接为路径变量）、start_time/end_time（时间范围，可选）、owner_id（监控负责人ID，TDC 系统用户 ID，可选）")
    public String getVideoTrend(
            @ToolParam(description = "抖音视频ID（数字），拼接为路径变量 /videos/trend/{videoId}") Integer videoId,
            @ToolParam(description = "起始时间，可选", required = false) String startTime,
            @ToolParam(description = "结束时间，可选", required = false) String endTime,
            @ToolParam(description = "监控负责人（TDC 系统用户 ID，数字），可选", required = false) Integer ownerId) {
        Map<String, String> params = params();
        putIfNotNull(params, "start_time", startTime);
        putIfNotNull(params, "end_time", endTime);
        putIfNotNull(params, "owner_id", ownerId);
        // @PathVariable 参数拼接到路径
        return executeGet("getVideoTrend", "/backend/douyin/monitor/videos/trend/" + videoId, params);
    }

    @Tool(description = "查询抖音监控达人列表，返回已监控的抖音达人及其视频数量等。"
            + "当用户想看监控了哪些抖音达人时使用。无需传入任何参数。")
    public String listOwners() {
        return executeGet("listOwners", "/backend/douyin/monitor/owners", params());
    }

    @Tool(description = "解析抖音视频URL，返回视频ID、达人、标题等元信息。"
            + "当用户想从抖音链接提取视频信息时使用。参数：url（抖音视频URL，必填）")
    public String parseDouyinUrl(
            @ToolParam(description = "抖音视频URL，用于提取视频ID等元信息") String url) {
        Map<String, String> body = new HashMap<>();
        body.put("url", url);
        return executePost("parseDouyinUrl", "/backend/douyin/monitor/parse-url", body);
    }

    // ==================== 抖音分发（DouyinDistributionController） ====================

    @Tool(description = "查询抖音分发列表，按播放增长等维度筛选歌曲在抖音的分发表现。"
            + "当用户想看哪些歌曲在抖音上分发效果较好时使用。"
            + "参数：page_num（页码，默认1）、page_size（每页条数，默认40）、date（查询日期，可选）、"
            + "type（统计类型：play=播放量,play_grow=播放增长,user_cnt=使用人数,user_cnt_grow=使用人数增长，默认play_grow）、"
            + "track_type（歌曲类型：all=全部,pass-pure-melody=纯净词，默认all）、"
            + "track_name（歌曲名，支持模糊匹配，可选）、artist_name（艺人名，支持模糊匹配，可选）、album_name（专辑名，支持模糊匹配，可选）。返回：分页列表。")
    public String listDistribution(
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认40，最大500", required = false) Integer pageSize,
            @ToolParam(description = "查询日期，可选", required = false) String date,
            @ToolParam(description = "统计类型：play=播放量,play_grow=播放增长,user_cnt=使用人数,user_cnt_grow=使用人数增长，默认play_grow", required = true) String type,
            @ToolParam(description = "歌曲类型：all=全部,pass-pure-melody=纯净词，默认all", required = true) String trackType,
            @ToolParam(description = "歌曲名，支持模糊匹配，可选", required = false) String trackName,
            @ToolParam(description = "艺人名，支持模糊匹配，可选", required = false) String artistName,
            @ToolParam(description = "专辑名，支持模糊匹配，可选", required = false) String albumName) {
        Map<String, String> params = params();
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 40);
        putIfNotNull(params, "date", date);
        // 必填参数带默认值兜底
        params.put("type", type != null ? type : "play_grow");
        params.put("track_type", trackType != null ? trackType : "all");
        putIfNotNull(params, "track_name", trackName);
        putIfNotNull(params, "artist_name", artistName);
        putIfNotNull(params, "album_name", albumName);
        return executeGet("listDistribution", "/backend/lab/douyin/distribution/list", params);
    }

    // ==================== 抖音排除规则（DouyinExclusionRuleController） ====================

    @Tool(description = "查询抖音排除规则列表，按类型筛选已配置的排除关键词规则。"
            + "当用户想看抖音监控配置了哪些排除规则时使用。"
            + "参数：page_num（页码，默认1）、page_size（每页条数，默认40）、type（规则类型，默认all）。返回：分页列表。")
    public String listExclusionRules(
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认40，最大500", required = false) Integer pageSize,
            @ToolParam(description = "规则类型，默认all") String type) {
        Map<String, String> params = params();
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 40);
        params.put("type", type != null ? type : "all");
        return executeGet("listExclusionRules", "/backend/lab/douyin/exclusion-rules/list", params);
    }

    @Tool(description = "创建抖音排除规则，将指定关键词加入排除名单，匹配的视频不会被监控。"
            + "当用户想屏蔽某些关键词相关的抖音视频时使用。"
            + "参数：type（规则类型，必填）、keyword（排除关键词，必填）。"
            + "后端以 @RequestParam 接收，参数经 POST 请求的 query string 传递。")
    public String createExclusionRule(
            @ToolParam(description = "规则类型（数字编码）") Integer type,
            @ToolParam(description = "排除关键词（字符串），命中的视频不会被监控") String keyword) {
        Map<String, String> params = params();
        params.put("type", String.valueOf(type));
        params.put("keyword", keyword);
        return executePostQuery("createExclusionRule", "/backend/lab/douyin/exclusion-rules/create", params);
    }

    @Tool(description = "删除抖音排除规则，将指定规则从排除名单中移除。"
            + "当用户想取消某个关键词的排除时使用。参数：id（规则ID，必填）。"
            + "后端以 @RequestParam 接收，参数经 POST 请求的 query string 传递。")
    public String deleteExclusionRule(
            @ToolParam(description = "排除规则 ID（数字）") Integer id) {
        Map<String, String> params = params();
        params.put("id", String.valueOf(id));
        return executePostQuery("deleteExclusionRule", "/backend/lab/douyin/exclusion-rules/delete", params);
    }

    // ==================== 抖音映射（DouyinTrackMappingController） ====================

    @Tool(description = "查询抖音歌曲映射列表，支持按 tsid、抖音ID、歌曲名、艺人、专辑等筛选。"
            + "当用户想查看抖音歌曲与曲库的映射关系时使用。"
            + "参数：page_num（页码，默认1）、page_size（每页条数，默认40）、tsid（曲库 TSID，字符串，可选）、"
            + "douyin_id（抖音ID，字符串，可选）、track（歌曲名，支持模糊匹配，可选）、artist（艺人名，支持模糊匹配，可选）、album（专辑名，支持模糊匹配，可选）、"
            + "order（排序字段：pub_time=发布时间,total_play=总播放，默认pub_time）、match（匹配状态：all=全部,1=已匹配,0=未匹配，默认all）。返回：分页列表。")
    public String listTrackMappings(
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认40，最大500", required = false) Integer pageSize,
            @ToolParam(description = "曲库 TSID（资产 ID），字符串，可选", required = false) String tsid,
            @ToolParam(description = "抖音ID，字符串，可选", required = false) String douyinId,
            @ToolParam(description = "歌曲名，支持模糊匹配，可选", required = false) String track,
            @ToolParam(description = "艺人名，支持模糊匹配，可选", required = false) String artist,
            @ToolParam(description = "专辑名，支持模糊匹配，可选", required = false) String album,
            @ToolParam(description = "排序字段：pub_time=发布时间,total_play=总播放，默认pub_time", required = false) String order,
            @ToolParam(description = "匹配状态：all=全部,1=已匹配,0=未匹配，默认all", required = false) String match) {
        Map<String, String> params = params();
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 40);
        putIfNotNull(params, "tsid", tsid);
        putIfNotNull(params, "douyin_id", douyinId);
        putIfNotNull(params, "track", track);
        putIfNotNull(params, "artist", artist);
        putIfNotNull(params, "album", album);
        // order/match 在 Controller 中是必填，这里带默认值兜底防止必填参数缺失
        params.put("order", order != null ? order : "pub_time");
        params.put("match", match != null ? match : "all");
        return executeGet("listTrackMappings", "/backend/lab/douyin/track-mapping/list", params);
    }

    @Tool(description = "查询指定曲库歌曲的抖音候选歌曲列表，用于人工匹配。"
            + "当用户想为某首曲库歌曲查找抖音上的候选视频/歌曲时使用。参数：tsid（曲库 TSID，字符串，必填）。返回：候选歌曲列表。")
    public String listCandidates(
            @ToolParam(description = "曲库 TSID（资产 ID），字符串") String tsid) {
        Map<String, String> params = params();
        params.put("tsid", tsid);
        return executeGet("listCandidates", "/backend/lab/douyin/track-mapping/candidates", params);
    }

    @Tool(description = "检查抖音歌曲是否已存在映射或已被监控。"
            + "当用户想在添加映射前确认抖音歌曲状态时使用。参数：url（抖音歌曲URL，必填）。返回：存在性检查结果。")
    public String checkDouyinTrack(
            @ToolParam(description = "抖音歌曲URL") String url) {
        Map<String, String> params = params();
        params.put("url", url);
        return executeGet("checkDouyinTrack", "/backend/lab/douyin/track-mapping/check", params);
    }

    @Tool(description = "确认抖音歌曲与曲库歌曲的匹配关系，建立正式映射。"
            + "当用户审核候选后确认某条抖音歌曲匹配正确时使用。"
            + "参数：tsid（曲库ID，必填）、douyin_track_id（抖音歌曲ID，必填）。"
            + "后端以 @RequestParam 接收，参数经 POST 请求的 query string 传递。")
    public String confirmMatch(
            @ToolParam(description = "曲库 TSID（资产 ID），字符串") String tsid,
            @ToolParam(description = "抖音歌曲ID，字符串") String douyinTrackId) {
        Map<String, String> params = params();
        params.put("tsid", tsid);
        params.put("douyin_track_id", douyinTrackId);
        return executePostQuery("confirmMatch", "/backend/lab/douyin/track-mapping/confirm", params);
    }

    @Tool(description = "拒绝抖音歌曲与曲库歌曲的匹配关系，将候选标记为不匹配。"
            + "当用户审核候选后认为某条抖音歌曲匹配错误时使用。"
            + "参数：tsid（曲库ID，必填）、douyin_track_id（抖音歌曲ID，必填）。"
            + "后端以 @RequestParam 接收，参数经 POST 请求的 query string 传递。")
    public String rejectMatch(
            @ToolParam(description = "曲库 TSID（资产 ID），字符串") String tsid,
            @ToolParam(description = "抖音歌曲ID，字符串") String douyinTrackId) {
        Map<String, String> params = params();
        params.put("tsid", tsid);
        params.put("douyin_track_id", douyinTrackId);
        return executePostQuery("rejectMatch", "/backend/lab/douyin/track-mapping/reject", params);
    }
}
