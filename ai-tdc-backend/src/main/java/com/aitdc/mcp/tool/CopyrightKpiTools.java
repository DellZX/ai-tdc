package com.aitdc.mcp.tool;

import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.client.TdcApiClient;
import com.aitdc.service.mcp.McpToolLogService;

/**
 * 版权中心 KPI 工具集。
 * 对应 center-data 后端 /center-data/backend/copyright-kpi/center-kpi/* 系列接口，
 * 覆盖版权中心 KPI 工作台汇总、月度对比、业务线占比、详情总量、版权方列表/趋势、
 * 歌曲/CP 表格、业务详情矩阵与市场份额等查询能力。
 *
 * <p>URL 拼接规则：base-url 已含 /center-data 前缀（见 application-local.yml），
 * 工具方法路径用 /backend/copyright-kpi/center-kpi/xxx 即可。</p>
 *
 * <p>参数名约定：Java 形参使用 camelCase（如 bizLine），
 * 放入 params Map 时使用 snake_case（如 biz_line），
 * 与 center-data Controller 的 @RequestParam(name=...) 完全一致。</p>
 *
 * @author ai-tdc
 * @date 2026-08-04
 */
@Component
public class CopyrightKpiTools extends BaseTdcTools {

    public CopyrightKpiTools(TdcApiClient tdcApiClient, McpToolLogService mcpToolLogService) {
        super(tdcApiClient, mcpToolLogService);
    }

    // ==================== 工作台 ====================

    @Tool(description = "查询版权中心KPI工作台汇总数据，包括整体播放量、版权方数量等概览指标。"
            + "当用户想看版权中心KPI总览时使用。"
            + "参数：year（年份，如2026，可选，默认当前年）、mode（统计模式，可选）")
    public String workbenchSummary(
            @ToolParam(description = "年份，如2026，可选", required = false) Integer year,
            @ToolParam(description = "统计模式，可选", required = false) String mode) {
        Map<String, String> params = params();
        putIfNotNull(params, "year", year);
        putIfNotNull(params, "mode", mode);
        return executeGet("workbenchSummary", "/backend/copyright-kpi/center-kpi/workbench/summary", params);
    }

    @Tool(description = "查询版权中心KPI工作台月度对比数据，返回各月份的指标对比序列。"
            + "当用户想看版权中心KPI不同月份之间的对比变化时使用。"
            + "参数：year（年份，如2026，可选，默认当前年）、mode（统计模式，可选）")
    public String workbenchOverallMonthCompare(
            @ToolParam(description = "年份，如2026，可选", required = false) Integer year,
            @ToolParam(description = "统计模式，可选", required = false) String mode) {
        Map<String, String> params = params();
        putIfNotNull(params, "year", year);
        putIfNotNull(params, "mode", mode);
        return executeGet("workbenchOverallMonthCompare",
                "/backend/copyright-kpi/center-kpi/workbench/overall-month-compare", params);
    }

    @Tool(description = "查询版权中心KPI工作台发行与播放对比数据，返回发行量与播放量的对比序列。"
            + "当用户想看版权中心KPI发行与播放的对比关系时使用。"
            + "参数：year（年份，如2026，可选，默认当前年）、mode（统计模式，可选）")
    public String workbenchTrackReleasePlayCompare(
            @ToolParam(description = "年份，如2026，可选", required = false) Integer year,
            @ToolParam(description = "统计模式，可选", required = false) String mode) {
        Map<String, String> params = params();
        putIfNotNull(params, "year", year);
        putIfNotNull(params, "mode", mode);
        return executeGet("workbenchTrackReleasePlayCompare",
                "/backend/copyright-kpi/center-kpi/workbench/track-release-play-compare", params);
    }

    @Tool(description = "查询版权中心KPI工作台业务线月表数据，返回各业务线按月份的指标明细。"
            + "当用户想看版权中心KPI各业务线分月度的数据表格时使用。"
            + "参数：year（年份，如2026，必填）、mode（统计模式，必填）、biz_line（业务线ID，可选）")
    public String workbenchBizlineMonthTable(
            @ToolParam(description = "年份，如2026") Integer year,
            @ToolParam(description = "统计模式") String mode,
            @ToolParam(description = "业务线ID，可选", required = false) Integer bizLine) {
        Map<String, String> params = params();
        params.put("year", String.valueOf(year));
        params.put("mode", mode);
        putIfNotNull(params, "biz_line", bizLine);
        return executeGet("workbenchBizlineMonthTable",
                "/backend/copyright-kpi/center-kpi/workbench/bizline-month-table", params);
    }

    @Tool(description = "查询版权中心KPI工作台业务线占比数据，返回各业务线在整体中的份额。"
            + "当用户想看版权中心KPI各业务线的占比分布时使用。"
            + "参数：year（年份，如2026，可选，默认当前年）、mode（统计模式，可选）")
    public String workbenchBizlineShare(
            @ToolParam(description = "年份，如2026，可选", required = false) Integer year,
            @ToolParam(description = "统计模式，可选", required = false) String mode) {
        Map<String, String> params = params();
        putIfNotNull(params, "year", year);
        putIfNotNull(params, "mode", mode);
        return executeGet("workbenchBizlineShare",
                "/backend/copyright-kpi/center-kpi/workbench/bizline-share", params);
    }

    // ==================== 详情 ====================

    @Tool(description = "查询版权中心KPI详情总量数据，返回按筛选条件汇总的总量指标。"
            + "当用户想看版权中心KPI详情页的总量概况时使用。"
            + "参数：start_month（起始月份，如2026-01，可选）、end_month（结束月份，如2026-06，可选）、"
            + "mode（统计模式，必填）、biz_line（业务线，可选）、source（数据来源，可选）、"
            + "song_release_year_type（歌曲发行年份类型，可选）、cp_import_year（CP入库年份，可选）、"
            + "sub_cp_id（子CP ID，可选）、cp_id（CP ID，可选）、table_tab（表格页签，可选）")
    public String detailTotals(
            @ToolParam(description = "起始月份，如2026-01，可选", required = false) String startMonth,
            @ToolParam(description = "结束月份，如2026-06，可选", required = false) String endMonth,
            @ToolParam(description = "统计模式") String mode,
            @ToolParam(description = "业务线，可选", required = false) String bizLine,
            @ToolParam(description = "数据来源，可选", required = false) String source,
            @ToolParam(description = "歌曲发行年份类型，可选", required = false) String songReleaseYearType,
            @ToolParam(description = "CP入库年份，可选", required = false) Integer cpImportYear,
            @ToolParam(description = "子CP ID，可选", required = false) Integer subCpId,
            @ToolParam(description = "CP ID，可选", required = false) Integer cpId,
            @ToolParam(description = "表格页签，可选", required = false) String tableTab) {
        Map<String, String> params = params();
        putIfNotNull(params, "start_month", startMonth);
        putIfNotNull(params, "end_month", endMonth);
        params.put("mode", mode);
        putIfNotNull(params, "biz_line", bizLine);
        putIfNotNull(params, "source", source);
        putIfNotNull(params, "song_release_year_type", songReleaseYearType);
        putIfNotNull(params, "cp_import_year", cpImportYear);
        putIfNotNull(params, "sub_cp_id", subCpId);
        putIfNotNull(params, "cp_id", cpId);
        putIfNotNull(params, "table_tab", tableTab);
        return executeGet("detailTotals", "/backend/copyright-kpi/center-kpi/detail/totals", params);
    }

    @Tool(description = "查询版权中心KPI版权方列表，返回按筛选条件过滤后的版权方明细。"
            + "当用户想看版权中心KPI涉及的版权方列表时使用。"
            + "参数：start_month（起始月份，如2026-01，可选）、end_month（结束月份，如2026-06，可选）、"
            + "mode（统计模式，必填）、biz_line（业务线，可选）、source（数据来源，可选）、"
            + "song_release_year_type（歌曲发行年份类型，可选）、cp_import_year（CP入库年份，可选）、"
            + "sub_cp_id（子CP ID，可选）、cp_id（CP ID，可选）、table_tab（表格页签，可选）")
    public String owners(
            @ToolParam(description = "起始月份，如2026-01，可选", required = false) String startMonth,
            @ToolParam(description = "结束月份，如2026-06，可选", required = false) String endMonth,
            @ToolParam(description = "统计模式") String mode,
            @ToolParam(description = "业务线，可选", required = false) String bizLine,
            @ToolParam(description = "数据来源，可选", required = false) String source,
            @ToolParam(description = "歌曲发行年份类型，可选", required = false) String songReleaseYearType,
            @ToolParam(description = "CP入库年份，可选", required = false) Integer cpImportYear,
            @ToolParam(description = "子CP ID，可选", required = false) Integer subCpId,
            @ToolParam(description = "CP ID，可选", required = false) Integer cpId,
            @ToolParam(description = "表格页签，可选", required = false) String tableTab) {
        Map<String, String> params = params();
        putIfNotNull(params, "start_month", startMonth);
        putIfNotNull(params, "end_month", endMonth);
        params.put("mode", mode);
        putIfNotNull(params, "biz_line", bizLine);
        putIfNotNull(params, "source", source);
        putIfNotNull(params, "song_release_year_type", songReleaseYearType);
        putIfNotNull(params, "cp_import_year", cpImportYear);
        putIfNotNull(params, "sub_cp_id", subCpId);
        putIfNotNull(params, "cp_id", cpId);
        putIfNotNull(params, "table_tab", tableTab);
        return executeGet("owners", "/backend/copyright-kpi/center-kpi/owners", params);
    }

    @Tool(description = "查询版权中心KPI详情子CP下拉选项，按关键词模糊匹配子CP。"
            + "当用户想在版权中心KPI详情筛选条件中选择子CP时使用。"
            + "参数：keyword（搜索关键词，必填）")
    public String detailSubCpOptions(
            @ToolParam(description = "搜索关键词，如子CP名称") String keyword) {
        Map<String, String> params = params();
        params.put("keyword", keyword);
        return executeGet("detailSubCpOptions",
                "/backend/copyright-kpi/center-kpi/detail/sub-cp-options", params);
    }

    @Tool(description = "查询版权中心KPI详情CP下拉选项，按关键词模糊匹配CP。"
            + "当用户想在版权中心KPI详情筛选条件中选择CP时使用。"
            + "参数：keyword（搜索关键词，必填）")
    public String detailCpOptions(
            @ToolParam(description = "搜索关键词，如CP名称") String keyword) {
        Map<String, String> params = params();
        params.put("keyword", keyword);
        return executeGet("detailCpOptions",
                "/backend/copyright-kpi/center-kpi/detail/cp-options", params);
    }

    @Tool(description = "查询版权中心KPI详情版权方趋势点数据，返回指定版权方的指标趋势序列。"
            + "当用户想看版权中心KPI某个或某些版权方的趋势变化时使用。"
            + "参数：start_month（起始月份，如2026-01，可选）、end_month（结束月份，如2026-06，可选）、"
            + "mode（统计模式，必填）、biz_line（业务线，可选）、source（数据来源，可选）、"
            + "song_release_year_type（歌曲发行年份类型，可选）、cp_import_year（CP入库年份，可选）、"
            + "sub_cp_id（子CP ID，可选）、cp_id（CP ID，可选）、table_tab（表格页签，可选）、"
            + "owner_ids（版权方ID列表，逗号分隔，可选）")
    public String detailOwnerPoints(
            @ToolParam(description = "起始月份，如2026-01，可选", required = false) String startMonth,
            @ToolParam(description = "结束月份，如2026-06，可选", required = false) String endMonth,
            @ToolParam(description = "统计模式") String mode,
            @ToolParam(description = "业务线，可选", required = false) String bizLine,
            @ToolParam(description = "数据来源，可选", required = false) String source,
            @ToolParam(description = "歌曲发行年份类型，可选", required = false) String songReleaseYearType,
            @ToolParam(description = "CP入库年份，可选", required = false) Integer cpImportYear,
            @ToolParam(description = "子CP ID，可选", required = false) Integer subCpId,
            @ToolParam(description = "CP ID，可选", required = false) Integer cpId,
            @ToolParam(description = "表格页签，可选", required = false) String tableTab,
            @ToolParam(description = "版权方ID列表，逗号分隔，如1,2,3，可选", required = false) String ownerIds) {
        Map<String, String> params = params();
        putIfNotNull(params, "start_month", startMonth);
        putIfNotNull(params, "end_month", endMonth);
        params.put("mode", mode);
        putIfNotNull(params, "biz_line", bizLine);
        putIfNotNull(params, "source", source);
        putIfNotNull(params, "song_release_year_type", songReleaseYearType);
        putIfNotNull(params, "cp_import_year", cpImportYear);
        putIfNotNull(params, "sub_cp_id", subCpId);
        putIfNotNull(params, "cp_id", cpId);
        putIfNotNull(params, "table_tab", tableTab);
        putIfNotNull(params, "owner_ids", ownerIds);
        return executeGet("detailOwnerPoints",
                "/backend/copyright-kpi/center-kpi/detail/owner-points", params);
    }

    @Tool(description = "查询版权中心KPI歌曲表格数据，返回按筛选与排序条件分页的歌曲明细。"
            + "当用户想看版权中心KPI歌曲维度的明细表格时使用。"
            + "参数：start_month（起始月份，如2026-01，可选）、end_month（结束月份，如2026-06，可选）、"
            + "mode（统计模式，必填）、biz_line（业务线，可选）、source（数据来源，可选）、"
            + "song_release_year_type（歌曲发行年份类型，可选）、cp_import_year（CP入库年份，可选）、"
            + "sub_cp_id（子CP ID，可选）、cp_id（CP ID，可选）、table_tab（表格页签，可选）、"
            + "sort_fields（排序字段，逗号分隔，可选）、sort_orders（排序方向，逗号分隔，可选）、"
            + "page_num（页码，默认1）、page_size（每页条数，默认20）")
    public String songTable(
            @ToolParam(description = "起始月份，如2026-01，可选", required = false) String startMonth,
            @ToolParam(description = "结束月份，如2026-06，可选", required = false) String endMonth,
            @ToolParam(description = "统计模式") String mode,
            @ToolParam(description = "业务线，可选", required = false) String bizLine,
            @ToolParam(description = "数据来源，可选", required = false) String source,
            @ToolParam(description = "歌曲发行年份类型，可选", required = false) String songReleaseYearType,
            @ToolParam(description = "CP入库年份，可选", required = false) Integer cpImportYear,
            @ToolParam(description = "子CP ID，可选", required = false) Integer subCpId,
            @ToolParam(description = "CP ID，可选", required = false) Integer cpId,
            @ToolParam(description = "表格页签，可选", required = false) String tableTab,
            @ToolParam(description = "排序字段，逗号分隔，如play_count,owner_count，可选", required = false) String sortFields,
            @ToolParam(description = "排序方向，逗号分隔，如desc,asc，可选", required = false) String sortOrders,
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认20", required = false) Integer pageSize) {
        Map<String, String> params = params();
        putIfNotNull(params, "start_month", startMonth);
        putIfNotNull(params, "end_month", endMonth);
        params.put("mode", mode);
        putIfNotNull(params, "biz_line", bizLine);
        putIfNotNull(params, "source", source);
        putIfNotNull(params, "song_release_year_type", songReleaseYearType);
        putIfNotNull(params, "cp_import_year", cpImportYear);
        putIfNotNull(params, "sub_cp_id", subCpId);
        putIfNotNull(params, "cp_id", cpId);
        putIfNotNull(params, "table_tab", tableTab);
        putIfNotNull(params, "sort_fields", sortFields);
        putIfNotNull(params, "sort_orders", sortOrders);
        putIfNotNull(params, "page_num", pageNum);
        putIfNotNull(params, "page_size", pageSize);
        return executeGet("songTable", "/backend/copyright-kpi/center-kpi/song-table", params);
    }

    @Tool(description = "查询版权中心KPI CP表格数据，返回按筛选与排序条件分页的CP明细。"
            + "当用户想看版权中心KPI CP维度的明细表格时使用。"
            + "参数：start_month（起始月份，如2026-01，可选）、end_month（结束月份，如2026-06，可选）、"
            + "mode（统计模式，必填）、biz_line（业务线，可选）、source（数据来源，可选）、"
            + "song_release_year_type（歌曲发行年份类型，可选）、cp_import_year（CP入库年份，可选）、"
            + "sub_cp_id（子CP ID，可选）、cp_id（CP ID，可选）、table_tab（表格页签，可选）、"
            + "sort_fields（排序字段，逗号分隔，可选）、sort_orders（排序方向，逗号分隔，可选）、"
            + "page_num（页码，默认1）、page_size（每页条数，默认20）")
    public String cpTable(
            @ToolParam(description = "起始月份，如2026-01，可选", required = false) String startMonth,
            @ToolParam(description = "结束月份，如2026-06，可选", required = false) String endMonth,
            @ToolParam(description = "统计模式") String mode,
            @ToolParam(description = "业务线，可选", required = false) String bizLine,
            @ToolParam(description = "数据来源，可选", required = false) String source,
            @ToolParam(description = "歌曲发行年份类型，可选", required = false) String songReleaseYearType,
            @ToolParam(description = "CP入库年份，可选", required = false) Integer cpImportYear,
            @ToolParam(description = "子CP ID，可选", required = false) Integer subCpId,
            @ToolParam(description = "CP ID，可选", required = false) Integer cpId,
            @ToolParam(description = "表格页签，可选", required = false) String tableTab,
            @ToolParam(description = "排序字段，逗号分隔，如play_count,owner_count，可选", required = false) String sortFields,
            @ToolParam(description = "排序方向，逗号分隔，如desc,asc，可选", required = false) String sortOrders,
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认20", required = false) Integer pageSize) {
        Map<String, String> params = params();
        putIfNotNull(params, "start_month", startMonth);
        putIfNotNull(params, "end_month", endMonth);
        params.put("mode", mode);
        putIfNotNull(params, "biz_line", bizLine);
        putIfNotNull(params, "source", source);
        putIfNotNull(params, "song_release_year_type", songReleaseYearType);
        putIfNotNull(params, "cp_import_year", cpImportYear);
        putIfNotNull(params, "sub_cp_id", subCpId);
        putIfNotNull(params, "cp_id", cpId);
        putIfNotNull(params, "table_tab", tableTab);
        putIfNotNull(params, "sort_fields", sortFields);
        putIfNotNull(params, "sort_orders", sortOrders);
        putIfNotNull(params, "page_num", pageNum);
        putIfNotNull(params, "page_size", pageSize);
        return executeGet("cpTable", "/backend/copyright-kpi/center-kpi/cp-table", params);
    }

    @Tool(description = "导出版权中心KPI详情数据，按筛选条件生成导出结果。"
            + "当用户想导出版权中心KPI详情数据时使用。"
            + "参数：start_month（起始月份，如2026-01，可选）、end_month（结束月份，如2026-06，可选）、"
            + "mode（统计模式，必填）、biz_line（业务线，可选）、source（数据来源，可选）、"
            + "song_release_year_type（歌曲发行年份类型，可选）、cp_import_year（CP入库年份，可选）、"
            + "sub_cp_id（子CP ID，可选）、cp_id（CP ID，可选）、table_tab（表格页签，可选）")
    public String exportDetail(
            @ToolParam(description = "起始月份，如2026-01，可选", required = false) String startMonth,
            @ToolParam(description = "结束月份，如2026-06，可选", required = false) String endMonth,
            @ToolParam(description = "统计模式") String mode,
            @ToolParam(description = "业务线，可选", required = false) String bizLine,
            @ToolParam(description = "数据来源，可选", required = false) String source,
            @ToolParam(description = "歌曲发行年份类型，可选", required = false) String songReleaseYearType,
            @ToolParam(description = "CP入库年份，可选", required = false) Integer cpImportYear,
            @ToolParam(description = "子CP ID，可选", required = false) Integer subCpId,
            @ToolParam(description = "CP ID，可选", required = false) Integer cpId,
            @ToolParam(description = "表格页签，可选", required = false) String tableTab) {
        Map<String, String> params = params();
        putIfNotNull(params, "start_month", startMonth);
        putIfNotNull(params, "end_month", endMonth);
        params.put("mode", mode);
        putIfNotNull(params, "biz_line", bizLine);
        putIfNotNull(params, "source", source);
        putIfNotNull(params, "song_release_year_type", songReleaseYearType);
        putIfNotNull(params, "cp_import_year", cpImportYear);
        putIfNotNull(params, "sub_cp_id", subCpId);
        putIfNotNull(params, "cp_id", cpId);
        putIfNotNull(params, "table_tab", tableTab);
        return executeGet("exportDetail", "/backend/copyright-kpi/center-kpi/detail/export", params);
    }

    // ==================== 业务详情 ====================

    @Tool(description = "查询版权中心KPI业务详情矩阵数据，返回按年份、模式、来源划分的业务矩阵。"
            + "当用户想看版权中心KPI业务详情的矩阵全貌时使用。"
            + "参数：year（年份，如2026，必填）、mode（统计模式，必填）、source（数据来源，必填）")
    public String bizDetailMatrix(
            @ToolParam(description = "年份，如2026") Integer year,
            @ToolParam(description = "统计模式") String mode,
            @ToolParam(description = "数据来源") String source) {
        Map<String, String> params = params();
        params.put("year", String.valueOf(year));
        params.put("mode", mode);
        params.put("source", source);
        return executeGet("bizDetailMatrix",
                "/backend/copyright-kpi/center-kpi/biz-detail/matrix", params);
    }

    @Tool(description = "查询版权中心KPI市场份额数据，返回按年份、模式、平台划分的市场份额。"
            + "当用户想看版权中心KPI市场份额分布时使用。"
            + "参数：year（年份，如2026，可选，默认当前年）、mode（统计模式，可选）、platform（平台，可选）")
    public String marketShare(
            @ToolParam(description = "年份，如2026，可选", required = false) Integer year,
            @ToolParam(description = "统计模式，可选", required = false) String mode,
            @ToolParam(description = "平台，可选", required = false) String platform) {
        Map<String, String> params = params();
        putIfNotNull(params, "year", year);
        putIfNotNull(params, "mode", mode);
        putIfNotNull(params, "platform", platform);
        return executeGet("marketShare",
                "/backend/copyright-kpi/center-kpi/biz-detail/market-share", params);
    }
}
