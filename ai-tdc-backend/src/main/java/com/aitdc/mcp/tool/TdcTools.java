package com.aitdc.mcp.tool;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.client.TdcApiClient;
import com.aitdc.service.mcp.McpToolLogService;

/**
 * TDC 杂项工具集：兜底处理没有专属工具类的 center-data 接口。
 * 涵盖：短链接、微信文章、TDC 用户、AR 艺人粉丝、Victor 白名单、Excel 匹配等。
 *
 * <p>对应 center-data 后端：
 * <ul>
 *   <li>/center-data/tdc-short-url/*</li>
 *   <li>/center-data/wechat/*</li>
 *   <li>/center-data/tdc/*</li>
 * </ul>
 *
 * @author ai-tdc
 * @date 2026-08-04
 */
@Component
public class TdcTools extends BaseTdcTools {

    public TdcTools(TdcApiClient tdcApiClient, McpToolLogService mcpToolLogService) {
        super(tdcApiClient, mcpToolLogService);
    }

    // ==================== 短链接 ====================

    @Tool(description = "查询当前用户创建的所有短链接列表。"
            + "当用户想看自己创建过哪些短链接时使用。参数：user_id（TDC 用户邮箱，必填）")
    public String listShortUrls(
            @ToolParam(description = "用户ID，TDC 用户邮箱（如 name@company.com）") String userId) {
        Map<String, String> params = params();
        params.put("user_id", userId);
        return executeGet("listShortUrls", "/tdc-short-url/query-by-user-id", params);
    }

    @Tool(description = "获取短链接详情及目标地址。"
            + "参数：user_id（TDC 用户邮箱，必填）、short_path（短路径，必填）")
    public String getShortUrl(
            @ToolParam(description = "用户ID，TDC 用户邮箱（如 name@company.com）") String userId,
            @ToolParam(description = "短链接路径，如 abc123") String shortPath) {
        Map<String, String> params = params();
        params.put("user_id", userId);
        params.put("short_path", shortPath);
        return executeGet("getShortUrl", "/tdc-short-url", params);
    }

    @Tool(description = "查询短链接的访问统计数据，包括 PV、UV 等。"
            + "参数：user_id（TDC 用户邮箱，必填）、short_path（短路径，必填）、"
            + "min_request_ts（起始时间戳，秒级，可选）、max_request_ts（结束时间戳，秒级，可选）")
    public String getShortUrlStat(
            @ToolParam(description = "用户ID，TDC 用户邮箱（如 name@company.com）") String userId,
            @ToolParam(description = "短链接路径") String shortPath,
            @ToolParam(description = "起始时间戳（秒级），可选", required = false) Long minRequestTs,
            @ToolParam(description = "结束时间戳（秒级），可选", required = false) Long maxRequestTs) {
        Map<String, String> params = params();
        params.put("user_id", userId);
        params.put("short_path", shortPath);
        putIfNotNull(params, "min_request_ts", minRequestTs);
        putIfNotNull(params, "max_request_ts", maxRequestTs);
        return executeGet("getShortUrlStat", "/tdc-short-url/stat", params);
    }

    @Tool(description = "创建新的短链接。"
            + "参数：user_id（TDC 用户邮箱，必填）、long_url（目标URL，必填）、"
            + "remark（备注，可选）、tag_list（标签列表，可选）")
    public String createShortUrl(
            @ToolParam(description = "用户ID，TDC 用户邮箱（如 name@company.com）") String userId,
            @ToolParam(description = "目标URL，需要缩短的长链接") String longUrl,
            @ToolParam(description = "备注说明，可选", required = false) String remark,
            @ToolParam(description = "标签列表，可选", required = false) Set<String> tagList) {
        Map<String, Object> body = new HashMap<>();
        body.put("user_id", userId);
        body.put("long_url", longUrl);
        if (remark != null) {
            body.put("remark", remark);
        }
        if (tagList != null && !tagList.isEmpty()) {
            body.put("tag_list", tagList);
        }
        return executePost("createShortUrl", "/tdc-short-url", body);
    }

    @Tool(description = "编辑已有短链接的目标地址或备注。"
            + "参数：user_id（TDC 用户邮箱，必填）、short_path（短路径，必填）、"
            + "long_url（新目标URL，可选）、remark（新备注，可选）、"
            + "tag_list（新标签列表，可选）")
    public String editShortUrl(
            @ToolParam(description = "用户ID，TDC 用户邮箱（如 name@company.com）") String userId,
            @ToolParam(description = "短链接路径，如 abc123") String shortPath,
            @ToolParam(description = "新目标URL，可选", required = false) String longUrl,
            @ToolParam(description = "新备注，可选", required = false) String remark,
            @ToolParam(description = "新标签列表，可选", required = false) Set<String> tagList) {
        Map<String, Object> body = new HashMap<>();
        body.put("user_id", userId);
        body.put("short_path", shortPath);
        if (longUrl != null) {
            body.put("long_url", longUrl);
        }
        if (remark != null) {
            body.put("remark", remark);
        }
        if (tagList != null && !tagList.isEmpty()) {
            body.put("tag_list", tagList);
        }
        return executePut("editShortUrl", "/tdc-short-url", body);
    }

    // ==================== 微信文章 ====================

    @Tool(description = "查询微信公众号文章列表，支持按公众号、关键词、时间范围搜索。"
            + "参数：page_num（页码，默认1）、page_size（每页条数，默认20）、"
            + "account_id（公众号ID，可选）、keyword（搜索关键词，可选）、"
            + "start_ts（起始时间戳，秒级，可选）、end_ts（结束时间戳，秒级，可选）")
    public String listWechatArticles(
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认20，最大500", required = false) Integer pageSize,
            @ToolParam(description = "公众号ID，可选", required = false) String accountId,
            @ToolParam(description = "搜索关键词，可选", required = false) String keyword,
            @ToolParam(description = "起始时间戳（秒级），可选", required = false) Long startTs,
            @ToolParam(description = "结束时间戳（秒级），可选", required = false) Long endTs) {
        Map<String, String> params = params();
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 20);
        putIfNotNull(params, "account_id", accountId);
        putIfNotNull(params, "keyword", keyword);
        putIfNotNull(params, "start_ts", startTs);
        putIfNotNull(params, "end_ts", endTs);
        return executeGet("listWechatArticles", "/wechat/articles", params);
    }

    @Tool(description = "获取微信公众号文章详情，包括正文内容、阅读数、点赞数等。"
            + "参数：article_id（文章ID，必填）")
    public String getWechatArticleDetail(
            @ToolParam(description = "文章ID（微信文章唯一标识，可从 listWechatArticles 返回结果获取）") String articleId) {
        return executeGet("getWechatArticleDetail",
                "/wechat/articles/" + articleId, null);
    }

    // ==================== TDC 用户 ====================

    @Tool(description = "按角色名查询 TDC 系统用户列表。"
            + "当用户想找出某个角色下的所有用户时使用。"
            + "参数：role_name（角色名，必填，如 admin、operator）")
    public String queryUserByRoleName(
            @ToolParam(description = "角色名，如 admin、operator") String roleName) {
        Map<String, String> params = params();
        params.put("role_name", roleName);
        return executeGet("queryUserByRoleName", "/tdc/user/query-by-role-name", params);
    }
}
