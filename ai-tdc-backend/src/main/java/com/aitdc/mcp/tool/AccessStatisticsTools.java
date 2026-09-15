package com.aitdc.mcp.tool;

import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.client.TdcApiClient;
import com.aitdc.service.mcp.McpToolLogService;

/**
 * 访问统计工具集：对应 center-data 后端 AccessStatisticsController。
 *
 * <p>提供 center-data 系统自身的访问数据统计：总览指标、页面访问排行、
 * API 调用统计、用户访问统计，均可按时间范围与关键词筛选。
 *
 * <p>对应 center-data 后端路径前缀：/center-data/backend/access-statistics
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Component
public class AccessStatisticsTools extends BaseTdcTools {

    private static final String PATH_PREFIX = "/backend/access-statistics";

    public AccessStatisticsTools(TdcApiClient tdcApiClient, McpToolLogService mcpToolLogService) {
        super(tdcApiClient, mcpToolLogService);
    }

    @Tool(description = "获取访问统计总览（PV/UV/请求数等概览指标）。"
            + "当用户想看系统整体访问量概览时使用。"
            + "参数：start_date（开始日期 yyyy-MM-dd，可选）、end_date（结束日期 yyyy-MM-dd，可选）、"
            + "include_anonymous（是否包含匿名访问，true/false，默认false）")
    public String getAccessOverview(
            @ToolParam(description = "开始日期 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期 yyyy-MM-dd，可选（含当日，与开始日期构成闭区间）", required = false) String endDate,
            @ToolParam(description = "是否包含匿名访问，默认false", required = false) Boolean includeAnonymous) {
        Map<String, String> params = params();
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        putIfNotNull(params, "include_anonymous", includeAnonymous);
        return executeGet("getAccessOverview", PATH_PREFIX + "/overview", params);
    }

    @Tool(description = "分页查询页面访问统计（每个页面的访问量排行）。"
            + "当用户想知道哪些页面被访问得最多时使用。"
            + "参数：start_date/end_date（日期范围，可选）、keyword（页面路径关键词，可选）、"
            + "user_id（用户ID，可选）、include_anonymous（是否含匿名，默认false）、"
            + "sort_field（排序字段，可选）、sort_order（asc/desc，默认desc）、"
            + "page_num（页码，默认1）、page_size（每页条数，默认20，最大200）")
    public String queryAccessPages(
            @ToolParam(description = "开始日期 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期 yyyy-MM-dd，可选（含当日，与开始日期构成闭区间）", required = false) String endDate,
            @ToolParam(description = "页面路径关键词，可选", required = false) String keyword,
            @ToolParam(description = "用户ID（TDC 后台用户数字ID），可选", required = false) Integer userId,
            @ToolParam(description = "是否包含匿名访问，默认false", required = false) Boolean includeAnonymous,
            @ToolParam(description = "排序字段，可选，如 pv/uv", required = false) String sortField,
            @ToolParam(description = "排序方向 asc/desc，默认desc", required = false) String sortOrder,
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认20，最大200", required = false) Integer pageSize) {
        Map<String, String> params = params();
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        putIfNotNull(params, "keyword", keyword);
        putIfNotNull(params, "user_id", userId);
        putIfNotNull(params, "include_anonymous", includeAnonymous);
        putIfNotNull(params, "sort_field", sortField);
        putIfNotNull(params, "sort_order", sortOrder);
        putIfNotNull(params, "page_num", pageNum);
        putIfNotNull(params, "page_size", pageSize);
        return executeGet("queryAccessPages", PATH_PREFIX + "/pages", params);
    }

    @Tool(description = "分页查询 API 访问统计（每个接口的调用量、成功率、耗时等）。"
            + "当用户想知道哪些接口被调用得最多、哪些接口报错多时使用。"
            + "参数：start_date/end_date（日期范围，可选）、keyword（接口路径关键词，可选）、"
            + "api_path（接口路径前缀，可选）、method（HTTP方法 GET/POST/PUT/PATCH/DELETE，可选）、"
            + "status_class（状态分类 success/error/4xx/5xx，可选）、user_id（用户ID，可选）、"
            + "include_anonymous（是否含匿名，默认false）、sort_field（排序字段，可选）、"
            + "sort_order（asc/desc，默认desc）、page_num（页码，默认1）、page_size（每页条数，默认20，最大200）")
    public String queryAccessApis(
            @ToolParam(description = "开始日期 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期 yyyy-MM-dd，可选（含当日，与开始日期构成闭区间）", required = false) String endDate,
            @ToolParam(description = "接口路径关键词，可选", required = false) String keyword,
            @ToolParam(description = "接口路径，可选", required = false) String apiPath,
            @ToolParam(description = "HTTP方法 GET/POST/PUT/PATCH/DELETE，可选", required = false) String method,
            @ToolParam(description = "状态分类 success/error/4xx/5xx，可选", required = false) String statusClass,
            @ToolParam(description = "用户ID（TDC 后台用户数字ID），可选", required = false) Integer userId,
            @ToolParam(description = "是否包含匿名访问，默认false", required = false) Boolean includeAnonymous,
            @ToolParam(description = "排序字段，可选，如调用次数", required = false) String sortField,
            @ToolParam(description = "排序方向 asc/desc，默认desc", required = false) String sortOrder,
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认20，最大200", required = false) Integer pageSize) {
        Map<String, String> params = params();
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        putIfNotNull(params, "keyword", keyword);
        putIfNotNull(params, "api_path", apiPath);
        putIfNotNull(params, "method", method);
        putIfNotNull(params, "status_class", statusClass);
        putIfNotNull(params, "user_id", userId);
        putIfNotNull(params, "include_anonymous", includeAnonymous);
        putIfNotNull(params, "sort_field", sortField);
        putIfNotNull(params, "sort_order", sortOrder);
        putIfNotNull(params, "page_num", pageNum);
        putIfNotNull(params, "page_size", pageSize);
        return executeGet("queryAccessApis", PATH_PREFIX + "/apis", params);
    }

    @Tool(description = "分页查询用户访问统计（每个用户的访问量、最近访问时间等）。"
            + "当用户想知道谁在用系统、用得最多的是谁时使用。"
            + "参数：start_date/end_date（日期范围，可选）、keyword（用户名/邮箱关键词，可选）、"
            + "sort_field（排序字段，可选）、sort_order（asc/desc，默认desc）、"
            + "page_num（页码，默认1）、page_size（每页条数，默认20，最大200）")
    public String queryAccessUsers(
            @ToolParam(description = "开始日期 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期 yyyy-MM-dd，可选（含当日，与开始日期构成闭区间）", required = false) String endDate,
            @ToolParam(description = "用户名/邮箱关键词，可选", required = false) String keyword,
            @ToolParam(description = "排序字段，可选，如访问次数", required = false) String sortField,
            @ToolParam(description = "排序方向 asc/desc，默认desc", required = false) String sortOrder,
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认20，最大200", required = false) Integer pageSize) {
        Map<String, String> params = params();
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        putIfNotNull(params, "keyword", keyword);
        putIfNotNull(params, "sort_field", sortField);
        putIfNotNull(params, "sort_order", sortOrder);
        putIfNotNull(params, "page_num", pageNum);
        putIfNotNull(params, "page_size", pageSize);
        return executeGet("queryAccessUsers", PATH_PREFIX + "/users", params);
    }
}
