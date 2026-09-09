package com.aitdc.mcp.tool;

import java.util.HashMap;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.client.TdcApiClient;
import com.aitdc.service.mcp.McpToolLogService;

/**
 * 平台曲目白名单工具集：对应 center-data 后端 DmhPlatTrackWhiteListController。
 *
 * <p>用于补全新发歌曲的"平台歌曲 ID + 公司唯一码 TSID"关系：
 * 查询/保存白名单、按 TSID 查歌曲信息、创建重点新歌平台匹配任务、删除白名单。
 *
 * <p>对应 center-data 后端路径前缀：/center-data/backend/dmh-plat-track-white-list
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Component
public class DmhWhitelistTools extends BaseTdcTools {

    private static final String PATH_PREFIX = "/backend/dmh-plat-track-white-list";

    public DmhWhitelistTools(TdcApiClient tdcApiClient, McpToolLogService mcpToolLogService) {
        super(tdcApiClient, mcpToolLogService);
    }

    @Tool(description = "查询平台曲目白名单列表（按 TSID 聚合展示，含歌曲信息）。"
            + "当用户想查找白名单里有哪些歌曲时使用。"
            + "注意：必须至少传一个筛选条件（tsid/track_name/artist_name/album_name），"
            + "无任何筛选条件时后端返回空列表；最多返回 1000 条。"
            + "参数：tsid（公司唯一码，可选）、track_name（歌曲名，可选）、"
            + "artist_name（艺人名，可选）、album_name（专辑名，可选）")
    public String listWhitelist(
            @ToolParam(description = "TSID 公司唯一码，可选", required = false) String tsid,
            @ToolParam(description = "歌曲名，可选", required = false) String trackName,
            @ToolParam(description = "艺人名，可选", required = false) String artistName,
            @ToolParam(description = "专辑名，可选", required = false) String albumName) {
        Map<String, String> params = params();
        putIfNotNull(params, "tsid", tsid);
        putIfNotNull(params, "track_name", trackName);
        putIfNotNull(params, "artist_name", artistName);
        putIfNotNull(params, "album_name", albumName);
        return executeGet("listWhitelist", PATH_PREFIX + "/list", params);
    }

    @Tool(description = "通过 TSID 查询单条歌曲信息（歌名/艺人/专辑等，走版权中心库）。"
            + "当用户拿到一个 TSID 想知道是哪首歌，或新增白名单前回显歌曲信息时使用。"
            + "参数：tsid（公司唯一码，必填）")
    public String getWhitelistTrackInfo(
            @ToolParam(description = "TSID 公司唯一码") String tsid) {
        Map<String, String> params = params();
        params.put("tsid", tsid);
        return executeGet("getWhitelistTrackInfo", PATH_PREFIX + "/track-info", params);
    }

    @Tool(description = "保存平台曲目白名单（新增或编辑），维护歌曲在各平台的第三方歌曲 ID。"
            + "当用户想给某首歌补充/修正 QQ、网易、酷狗、酷我的平台歌曲 ID 时使用。"
            + "参数：tsid（公司唯一码，必填）、qq_music_id（QQ音乐歌曲ID，可选，空表示删除该平台关系）、"
            + "netease_id（网易云音乐歌曲ID，可选）、kugou_id（酷狗音乐歌曲ID，可选）、"
            + "kuwo_id（酷我音乐歌曲ID，可选）")
    public String saveWhitelist(
            @ToolParam(description = "TSID 公司唯一码") String tsid,
            @ToolParam(description = "QQ音乐第三方歌曲ID，可选", required = false) String qqMusicId,
            @ToolParam(description = "网易云音乐第三方歌曲ID，可选", required = false) String neteaseId,
            @ToolParam(description = "酷狗音乐第三方歌曲ID，可选", required = false) String kugouId,
            @ToolParam(description = "酷我音乐第三方歌曲ID，可选", required = false) String kuwoId) {
        // 后端 @RequestBody 反序列化为 snake_case 契约（与 center-data 前端一致）
        Map<String, Object> body = new HashMap<>();
        body.put("tsid", tsid);
        putBodyIfNotNull(body, "qq_music_id", qqMusicId);
        putBodyIfNotNull(body, "netease_id", neteaseId);
        putBodyIfNotNull(body, "kugou_id", kugouId);
        putBodyIfNotNull(body, "kuwo_id", kuwoId);
        return executePost("saveWhitelist", PATH_PREFIX + "/save", body);
    }

    @Tool(description = "创建重点新歌平台匹配任务：只填 TSID 和各平台上线时间，"
            + "后端会每10分钟自动匹配一次平台歌曲 ID，直到截止时间。"
            + "当用户想为一首即将上线的新歌自动匹配各平台歌曲 ID 时使用。"
            + "参数：tsid（公司唯一码，必填）、qq_online_time（QQ音乐上线时间 yyyy-MM-dd HH:mm:ss，可选，空=该平台不上线）、"
            + "netease_online_time（网易云上线时间，可选）、kugou_online_time（酷狗上线时间，可选）、"
            + "kuwo_online_time（酷我上线时间，可选）、"
            + "deadline_time（匹配截止时间 yyyy-MM-dd HH:mm:ss，可选，空=最晚上线时间+1小时）")
    public String createWhitelistMatchTask(
            @ToolParam(description = "TSID 公司唯一码") String tsid,
            @ToolParam(description = "QQ音乐上线时间 yyyy-MM-dd HH:mm:ss，可选", required = false) String qqOnlineTime,
            @ToolParam(description = "网易云上线时间 yyyy-MM-dd HH:mm:ss，可选", required = false) String neteaseOnlineTime,
            @ToolParam(description = "酷狗上线时间 yyyy-MM-dd HH:mm:ss，可选", required = false) String kugouOnlineTime,
            @ToolParam(description = "酷我上线时间 yyyy-MM-dd HH:mm:ss，可选", required = false) String kuwoOnlineTime,
            @ToolParam(description = "匹配截止时间 yyyy-MM-dd HH:mm:ss，可选", required = false) String deadlineTime) {
        Map<String, Object> body = new HashMap<>();
        body.put("tsid", tsid);
        putBodyIfNotNull(body, "qq_online_time", qqOnlineTime);
        putBodyIfNotNull(body, "netease_online_time", neteaseOnlineTime);
        putBodyIfNotNull(body, "kugou_online_time", kugouOnlineTime);
        putBodyIfNotNull(body, "kuwo_online_time", kuwoOnlineTime);
        putBodyIfNotNull(body, "deadline_time", deadlineTime);
        return executePost("createWhitelistMatchTask", PATH_PREFIX + "/save-match-task", body);
    }

    @Tool(description = "删除白名单：逻辑删除整首歌（该 TSID）的所有平台白名单记录。"
            + "当用户想把某首歌从白名单中移除时使用。"
            + "参数：tsid（公司唯一码，必填）")
    public String deleteWhitelist(
            @ToolParam(description = "TSID 公司唯一码") String tsid) {
        Map<String, String> params = params();
        params.put("tsid", tsid);
        return executeWithLog("deleteWhitelist", params.toString(), () ->
                tdcApiClient.delete(PATH_PREFIX + "/delete", params));
    }

    /** 向 JSON body 中放入非 null 值（save 类接口空值表示删除平台关系，由后端判断，这里只过滤 null） */
    private void putBodyIfNotNull(Map<String, Object> body, String key, Object value) {
        if (value != null) {
            body.put(key, value);
        }
    }
}
