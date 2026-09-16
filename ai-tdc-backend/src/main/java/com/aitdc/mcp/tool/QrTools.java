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
 * 快链（二维码短链）工具集：对应 center-data 后端 QrController。
 *
 * <p>涵盖：快链数据看板、快链新建/列表/详情/修改、被分享记录查询、
 * 添加分享/取消分享、标签列表、访问分析（访问量/UV/趋势/终端/地域分布）。
 *
 * <p>对应 center-data 后端路径前缀：/center-data/backend/qr
 *
 * @author ai-tdc
 * @date 2026-09-17
 */
@Component
public class QrTools extends BaseTdcTools {

    private static final String PATH_PREFIX = "/backend/qr";

    public QrTools(TdcApiClient tdcApiClient, McpToolLogService mcpToolLogService) {
        super(tdcApiClient, mcpToolLogService);
    }

    // ==================== 看板与标签 ====================

    @Tool(description = "【快链·数据看板】查询当前用户的快链数据看板：快链总数、被分享快链总数、"
            + "近7天/累计访问量、近7天/累计热门快链、访问地域TOP。"
            + "当用户想了解快链整体概况时使用。无参数。"
            + "返回：看板统计 JSON（total_links、total_shared_links、total_visit_7day、"
            + "total_visit_lifetime、trending_7day、trending_lifetime、top_locations）。")
    public String getDashboard() {
        return executeGet("getDashboard", PATH_PREFIX + "/dashboard", null);
    }

    @Tool(description = "【快链·标签列表】查询当前用户可用的快链标签列表。"
            + "当用户想了解有哪些标签可用于筛选或设置时使用。无参数。"
            + "返回：标签列表 JSON（list 字段为字符串数组）。")
    public String getTags() {
        return executeGet("getTags", PATH_PREFIX + "/tags", null);
    }

    // ==================== 快链管理 ====================

    @Tool(description = "【快链·新建】根据原始网址创建快链（二维码短链），生成短链地址。"
            + "当用户想把一个长网址转成短链时使用。"
            + "参数：long_url（原始网址，必填，需以 http:// 或 https:// 开头，最长1000字符）。"
            + "返回：新建的短链信息 JSON（含 id、short_url、short_path、long_url、remark、create_ts、tag_list）。")
    public String createLink(
            @ToolParam(description = "原始网址，需以 http:// 或 https:// 开头，最长1000字符") String longUrl) {
        Map<String, Object> body = new HashMap<>();
        body.put("long_url", longUrl);
        return executePost("createLink", PATH_PREFIX + "/links", body);
    }

    @Tool(description = "【快链·列表】分页查询快链列表，支持备注/标签/状态/范围筛选与排序，"
            + "每条含总访问量、近7天/近30天访问量。当用户想查看或搜索快链时使用。"
            + "参数：page_num（页码，默认1）、page_size（每页条数，默认40，最大100）、"
            + "remark（备注关键词，可选）、tag（标签，可选）、"
            + "status（状态筛选，取值 1/2/all，默认1）、role（范围筛选，取值 1/2/3/all，默认all）、"
            + "sort_field（排序字段：create_time创建时间（默认）/total_request总访问量/"
            + "total_request_7day近7天访问量/total_request_30day近30天访问量，可选）、"
            + "sort_order（排序方向，取值 asc/desc，默认desc，可选）。"
            + "返回：快链分页列表 JSON（PageInfo，含 short_url、long_url、remark、tags、total_request 等）。")
    public String getLinks(
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认40，最大100", required = false) Integer pageSize,
            @ToolParam(description = "备注关键词，可选", required = false) String remark,
            @ToolParam(description = "标签，可选", required = false) String tag,
            @ToolParam(description = "状态筛选，取值 1/2/all，默认1", required = false) String status,
            @ToolParam(description = "范围筛选，取值 1/2/3/all，默认all", required = false) String role,
            @ToolParam(description = "排序字段：create_time/total_request/total_request_7day/total_request_30day，默认create_time", required = false) String sortField,
            @ToolParam(description = "排序方向，取值 asc/desc，默认desc", required = false) String sortOrder) {
        Map<String, String> params = params();
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 40);
        putIfNotNull(params, "remark", remark);
        putIfNotNull(params, "tag", tag);
        putIfNotNull(params, "status", status);
        putIfNotNull(params, "role", role);
        putIfNotNull(params, "sort_field", sortField);
        putIfNotNull(params, "sort_order", sortOrder);
        return executeGet("getLinks", PATH_PREFIX + "/links", params);
    }

    @Tool(description = "【快链·详情】按 ID 查询单条快链详情，含是否可编辑/可分享（本人创建时）及分享用户列表。"
            + "当用户想查看某条快链的完整信息时使用。"
            + "参数：id（快链ID，必填）。"
            + "返回：快链详情 JSON（含 short_url、long_url、remark、tags、can_edit、can_share、shares 等）。")
    public String getLink(
            @ToolParam(description = "快链ID") Integer id) {
        return executeGet("getLink", PATH_PREFIX + "/links/" + id, null);
    }

    @Tool(description = "【快链·修改】按 ID 修改快链的原始网址、备注、标签。"
            + "当用户想更新某条快链的信息时使用。"
            + "参数：id（快链ID，必填）、long_url（新原始网址，可选，需以 http:// 或 https:// 开头，最长1000字符）、"
            + "remark（备注，可选，最长255字符）、tags（标签列表，可选，逗号分隔，每个标签1-50字符，最多20个）。"
            + "返回：修改后的短链信息 JSON。")
    public String updateLink(
            @ToolParam(description = "快链ID") Integer id,
            @ToolParam(description = "新原始网址，需以 http:// 或 https:// 开头，最长1000字符，可选", required = false) String longUrl,
            @ToolParam(description = "备注，最长255字符，可选", required = false) String remark,
            @ToolParam(description = "标签列表，逗号分隔，每个标签1-50字符，最多20个，可选", required = false) String tags) {
        Map<String, Object> body = new HashMap<>();
        putBodyIfNotNull(body, "long_url", longUrl);
        putBodyIfNotNull(body, "remark", remark);

        List<String> tagList = parseStringList(tags);
        if (tagList != null) {
            body.put("tags", tagList);
        }
        return executePut("updateLink", PATH_PREFIX + "/links/" + id, body);
    }

    // ==================== 分享管理 ====================

    @Tool(description = "【快链·被分享列表】分页查询当前用户快链的被分享记录，每条含被分享用户（shared_user）。"
            + "当用户想查看自己的快链分享给了哪些人时使用。"
            + "参数：user（按被分享用户前缀筛选，可选）、sort_field（排序字段，仅支持 create_time，可选）、"
            + "sort_order（排序方向，取值 asc/desc，默认desc，可选）、page_num（页码，默认1）、"
            + "page_size（每页条数，默认40，最大100）。"
            + "返回：被分享快链分页列表 JSON（PageInfo）。")
    public String getSharedLinks(
            @ToolParam(description = "被分享用户前缀筛选，可选", required = false) String sharedUser,
            @ToolParam(description = "排序字段，仅支持 create_time，可选", required = false) String sortField,
            @ToolParam(description = "排序方向，取值 asc/desc，默认desc", required = false) String sortOrder,
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认40，最大100", required = false) Integer pageSize) {
        Map<String, String> params = params();
        putIfNotNull(params, "user", sharedUser);
        putIfNotNull(params, "sort_field", sortField);
        putIfNotNull(params, "sort_order", sortOrder);
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 40);
        return executeGet("getSharedLinks", PATH_PREFIX + "/shared-links", params);
    }

    @Tool(description = "【快链·添加分享】把快链分享给指定用户。"
            + "当用户想把自己创建的快链分享给其他用户时使用。"
            + "参数：id（快链ID，必填）、user_email（被分享用户邮箱，必填）。"
            + "返回：true 表示分享成功。")
    public String addShare(
            @ToolParam(description = "快链ID") Integer id,
            @ToolParam(description = "被分享用户邮箱") String userEmail) {
        Map<String, Object> body = new HashMap<>();
        body.put("user_email", userEmail);
        return executePost("addShare", PATH_PREFIX + "/links/" + id + "/shares", body);
    }

    @Tool(description = "【快链·取消分享】取消指定用户对快链的分享。"
            + "当用户想收回某用户对快链的分享时使用。"
            + "参数：id（快链ID，必填）、user_email（被取消分享的用户邮箱，必填）。"
            + "返回：true 表示取消成功。")
    public String removeShare(
            @ToolParam(description = "快链ID") Integer id,
            @ToolParam(description = "被取消分享的用户邮箱") String userEmail) {
        Map<String, String> params = params();
        params.put("user_email", userEmail);
        return executeWithLog("removeShare", params.toString(), () ->
                tdcApiClient.delete(PATH_PREFIX + "/links/" + id + "/shares", params));
    }

    // ==================== 访问分析 ====================

    @Tool(description = "【快链·访问分析】按 ID 查询快链访问分析：总/近24小时/近7天访问量与UV，"
            + "24小时/7天/30天/180天访问趋势，终端、App、省份、城市分布。"
            + "当用户想分析某条快链的扫码/访问情况时使用。"
            + "参数：id（快链ID，必填）。"
            + "返回：访问分析 JSON（total_request、total_uv、trend_24hour、trend_7day、trend_30day、"
            + "trend_180day、terminals、apps、provinces、cities 等）。")
    public String getAnalytics(
            @ToolParam(description = "快链ID") Integer id) {
        return executeGet("getAnalytics", PATH_PREFIX + "/links/" + id + "/analytics", null);
    }

    /** 向 JSON body 中放入非 null 值（更新类接口仅传用户明确提供的字段）。 */
    private void putBodyIfNotNull(Map<String, Object> body, String key, Object value) {
        if (value != null) {
            body.put(key, value);
        }
    }
}
