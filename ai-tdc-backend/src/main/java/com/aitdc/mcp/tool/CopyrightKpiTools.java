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

    @Tool(description = "【版权KPI·工作台·汇总指标】查询版权中心KPI工作台汇总数据，包括整体播放量、版权方数量等概览指标。"
            + "当用户想看版权中心KPI总览时使用。"
            + "参数：year（年份，如2026，可选，不传默认当前年）、mode（统计口径，可选，取值 trend=趋势播放 / settlement=结算播放）。"
            + "返回：汇总指标")
    public String workbenchSummary(
            @ToolParam(description = "年份，如2026，可选，不传默认当前年", required = false) Integer year,
            @ToolParam(description = "统计口径，可选，取值 trend=趋势播放 / settlement=结算播放", required = false) String mode) {
        Map<String, String> params = params();
        putIfNotNull(params, "year", year);
        putIfNotNull(params, "mode", mode);
        return executeGet("workbenchSummary", "/backend/copyright-kpi/center-kpi/workbench/summary", params);
    }

    @Tool(description = "【版权KPI·工作台·月度对比序列】查询版权中心KPI工作台月度对比数据，返回各月份的指标对比序列。"
            + "当用户想看版权中心KPI不同月份之间的对比变化时使用。"
            + "参数：year（年份，如2026，可选，不传默认当前年）、mode（统计口径，可选，取值 trend=趋势播放 / settlement=结算播放）。"
            + "返回：月度对比序列")
    public String workbenchOverallMonthCompare(
            @ToolParam(description = "年份，如2026，可选，不传默认当前年", required = false) Integer year,
            @ToolParam(description = "统计口径，可选，取值 trend=趋势播放 / settlement=结算播放", required = false) String mode) {
        Map<String, String> params = params();
        putIfNotNull(params, "year", year);
        putIfNotNull(params, "mode", mode);
        return executeGet("workbenchOverallMonthCompare",
                "/backend/copyright-kpi/center-kpi/workbench/overall-month-compare", params);
    }

    @Tool(description = "【版权KPI·工作台·发行vs播放对比序列】查询版权中心KPI工作台发行与播放对比数据，返回发行量与播放量的对比序列。"
            + "当用户想看版权中心KPI发行与播放的对比关系时使用。"
            + "参数：year（年份，如2026，可选，不传默认当前年）、mode（统计口径，可选，取值 trend=趋势播放 / settlement=结算播放）。"
            + "返回：对比序列")
    public String workbenchTrackReleasePlayCompare(
            @ToolParam(description = "年份，如2026，可选，不传默认当前年", required = false) Integer year,
            @ToolParam(description = "统计口径，可选，取值 trend=趋势播放 / settlement=结算播放", required = false) String mode) {
        Map<String, String> params = params();
        putIfNotNull(params, "year", year);
        putIfNotNull(params, "mode", mode);
        return executeGet("workbenchTrackReleasePlayCompare",
                "/backend/copyright-kpi/center-kpi/workbench/track-release-play-compare", params);
    }

    @Tool(description = "【版权KPI·工作台·业务线×月份明细表】查询版权中心KPI工作台业务线月表数据，返回各业务线按月份的指标明细。"
            + "当用户想看版权中心KPI各业务线分月度的数据表格时使用。"
            + "参数：year（年份，如2026，必填）、mode（统计口径，必填，取值 trend=趋势播放 / settlement=结算播放）、"
            + "biz_line（业务线ID，可选，取值 0=其他 / 1=内容拓展 / 2=秀动发行 / 3=版权演出 / -1=未匹配）。"
            + "返回：业务线×月份明细表（非分页）")
    public String workbenchBizlineMonthTable(
            @ToolParam(description = "年份，如2026", required = true) Integer year,
            @ToolParam(description = "统计口径，取值 trend=趋势播放 / settlement=结算播放", required = true) String mode,
            @ToolParam(description = "业务线ID，可选，取值 0=其他 / 1=内容拓展 / 2=秀动发行 / 3=版权演出 / -1=未匹配", required = false) Integer bizLine) {
        Map<String, String> params = params();
        params.put("year", String.valueOf(year));
        params.put("mode", mode);
        putIfNotNull(params, "biz_line", bizLine);
        return executeGet("workbenchBizlineMonthTable",
                "/backend/copyright-kpi/center-kpi/workbench/bizline-month-table", params);
    }

    @Tool(description = "【版权KPI·工作台·业务线占比分布】查询版权中心KPI工作台业务线占比数据，返回各业务线在整体中的份额。"
            + "当用户想看版权中心KPI各业务线的占比分布时使用。"
            + "参数：year（年份，如2026，可选，不传默认当前年）、mode（统计口径，可选，取值 trend=趋势播放 / settlement=结算播放）。"
            + "返回：占比分布")
    public String workbenchBizlineShare(
            @ToolParam(description = "年份，如2026，可选，不传默认当前年", required = false) Integer year,
            @ToolParam(description = "统计口径，可选，取值 trend=趋势播放 / settlement=结算播放", required = false) String mode) {
        Map<String, String> params = params();
        putIfNotNull(params, "year", year);
        putIfNotNull(params, "mode", mode);
        return executeGet("workbenchBizlineShare",
                "/backend/copyright-kpi/center-kpi/workbench/bizline-share", params);
    }

    // ==================== 详情 ====================

    @Tool(description = "【版权KPI·详情·总量汇总】查询版权中心KPI详情总量数据，返回按筛选条件汇总的总量指标。"
            + "当用户想看版权中心KPI详情页的总量概况时使用。"
            + "参数：start_month（起始月份，格式YYYY-MM，如2026-01，可选）、end_month（结束月份，格式YYYY-MM，如2026-06，可选，统计区间含结束当月）、"
            + "mode（统计口径，必填，trend=趋势播放 / settlement=结算播放）、biz_line（业务线，可选，取值 0=其他 / 1=内容拓展 / "
            + "2=秀动发行 / 3=版权演出 / -1=未匹配）、source（数据来源渠道id列表，可选：86=TME整体, 87=QQ音乐, 88=酷我音乐, 89=酷狗音乐）、"
            + "song_release_year_type（歌曲发行年份类型，可选，取值 all=全部 / 0=当年入库 / -1=当年之前入库）、"
            + "cp_import_year（CP入库年份，可选）、sub_cp_id（子CP ID，可选，填了则必须同时填cp_id）、"
            + "cp_id（父CP ID，可选）、table_tab（表格页签，可选，取值 song=歌曲 / cp=CP）。"
            + "返回：月度汇总序列")
    public String detailTotals(
            @ToolParam(description = "起始月份，格式YYYY-MM，如2026-01，可选", required = false) String startMonth,
            @ToolParam(description = "结束月份，格式YYYY-MM，如2026-06，可选（统计区间含结束当月）", required = false) String endMonth,
            @ToolParam(description = "统计口径，必填，trend=趋势播放 / settlement=结算播放", required = true) String mode,
            @ToolParam(description = "业务线，可选，取值 0=其他 / 1=内容拓展 / 2=秀动发行 / 3=版权演出 / -1=未匹配", required = false) String bizLine,
            @ToolParam(description = "数据来源渠道id列表（仅TME体系4个值），可选，多个用逗号分隔：86=TME整体, 87=QQ音乐, 88=酷我音乐, 89=酷狗音乐；传其他渠道ID无效", required = false) String source,
            @ToolParam(description = "歌曲发行年份类型，可选，取值 all=全部 / 0=当年入库 / -1=当年之前入库", required = false) String songReleaseYearType,
            @ToolParam(description = "CP入库年份，可选", required = false) Integer cpImportYear,
            @ToolParam(description = "子CP ID，可选，填了则必须同时填cp_id", required = false) Integer subCpId,
            @ToolParam(description = "父CP ID，可选", required = false) Integer cpId,
            @ToolParam(description = "表格页签，可选，取值 song=歌曲 / cp=CP", required = false) String tableTab) {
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

    @Tool(description = "【版权KPI·详情·版权方列表】查询版权中心KPI版权方列表，返回按筛选条件过滤后的版权方明细。"
            + "当用户想看版权中心KPI涉及的版权方列表时使用。"
            + "参数：start_month（起始月份，格式YYYY-MM，如2026-01，可选）、end_month（结束月份，格式YYYY-MM，如2026-06，可选，统计区间含结束当月）、"
            + "mode（统计口径，必填，trend=趋势播放 / settlement=结算播放）、biz_line（业务线，可选，取值 0=其他 / 1=内容拓展 / "
            + "2=秀动发行 / 3=版权演出 / -1=未匹配）、source（数据来源渠道id列表，可选：86=TME整体, 87=QQ音乐, 88=酷我音乐, 89=酷狗音乐）、"
            + "song_release_year_type（歌曲发行年份类型，可选，取值 all=全部 / 0=当年入库 / -1=当年之前入库）、"
            + "cp_import_year（CP入库年份，可选）、sub_cp_id（子CP ID，可选，填了则必须同时填cp_id）、"
            + "cp_id（父CP ID，可选）、table_tab（表格页签，可选，取值 song=歌曲 / cp=CP）。"
            + "返回：版权方列表（非分页）")
    public String owners(
            @ToolParam(description = "起始月份，格式YYYY-MM，如2026-01，可选", required = false) String startMonth,
            @ToolParam(description = "结束月份，格式YYYY-MM，如2026-06，可选（统计区间含结束当月）", required = false) String endMonth,
            @ToolParam(description = "统计口径，必填，trend=趋势播放 / settlement=结算播放", required = true) String mode,
            @ToolParam(description = "业务线，可选，取值 0=其他 / 1=内容拓展 / 2=秀动发行 / 3=版权演出 / -1=未匹配", required = false) String bizLine,
            @ToolParam(description = "数据来源渠道id列表（仅TME体系4个值），可选，多个用逗号分隔：86=TME整体, 87=QQ音乐, 88=酷我音乐, 89=酷狗音乐；传其他渠道ID无效", required = false) String source,
            @ToolParam(description = "歌曲发行年份类型，可选，取值 all=全部 / 0=当年入库 / -1=当年之前入库", required = false) String songReleaseYearType,
            @ToolParam(description = "CP入库年份，可选", required = false) Integer cpImportYear,
            @ToolParam(description = "子CP ID，可选，填了则必须同时填cp_id", required = false) Integer subCpId,
            @ToolParam(description = "父CP ID，可选", required = false) Integer cpId,
            @ToolParam(description = "表格页签，可选，取值 song=歌曲 / cp=CP", required = false) String tableTab) {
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

    @Tool(description = "【下拉选项·子CP】查询版权中心KPI详情子CP下拉选项，按关键词模糊匹配子CP（返回下拉列表选项）。"
            + "当用户想在版权中心KPI详情筛选条件中选择子CP时使用。"
            + "参数：keyword（搜索关键词，必填，子CP名称模糊匹配）。"
            + "返回：选项列表（非分页）")
    public String detailSubCpOptions(
            @ToolParam(description = "搜索关键词，子CP名称模糊匹配，必填", required = true) String keyword) {
        Map<String, String> params = params();
        params.put("keyword", keyword);
        return executeGet("detailSubCpOptions",
                "/backend/copyright-kpi/center-kpi/detail/sub-cp-options", params);
    }

    @Tool(description = "【下拉选项·CP】查询版权中心KPI详情CP下拉选项，按关键词模糊匹配CP（返回下拉列表选项）。"
            + "当用户想在版权中心KPI详情筛选条件中选择CP时使用。"
            + "参数：keyword（搜索关键词，必填，CP名称模糊匹配）。"
            + "返回：选项列表（非分页）")
    public String detailCpOptions(
            @ToolParam(description = "搜索关键词，CP名称模糊匹配，必填", required = true) String keyword) {
        Map<String, String> params = params();
        params.put("keyword", keyword);
        return executeGet("detailCpOptions",
                "/backend/copyright-kpi/center-kpi/detail/cp-options", params);
    }

    @Tool(description = "【版权KPI·详情·版权方趋势点序列】查询版权中心KPI详情版权方趋势点数据，返回指定版权方的指标趋势序列。"
            + "当用户想看版权中心KPI某个或某些版权方的趋势变化时使用。"
            + "参数：start_month（起始月份，格式YYYY-MM，如2026-01，可选）、end_month（结束月份，格式YYYY-MM，如2026-06，可选，统计区间含结束当月）、"
            + "mode（统计口径，必填，trend=趋势播放 / settlement=结算播放）、biz_line（业务线，可选，取值 0=其他 / 1=内容拓展 / "
            + "2=秀动发行 / 3=版权演出 / -1=未匹配）、source（数据来源渠道id列表，可选：86=TME整体, 87=QQ音乐, 88=酷我音乐, 89=酷狗音乐）、"
            + "song_release_year_type（歌曲发行年份类型，可选，取值 all=全部 / 0=当年入库 / -1=当年之前入库）、"
            + "cp_import_year（CP入库年份，可选）、sub_cp_id（子CP ID，可选，填了则必须同时填cp_id）、"
            + "cp_id（父CP ID，可选）、table_tab（表格页签，可选，取值 song=歌曲 / cp=CP）、"
            + "owner_ids（版权方ID列表，逗号分隔，如1,2,3，可选）。"
            + "返回：版权方趋势序列")
    public String detailOwnerPoints(
            @ToolParam(description = "起始月份，格式YYYY-MM，如2026-01，可选", required = false) String startMonth,
            @ToolParam(description = "结束月份，格式YYYY-MM，如2026-06，可选（统计区间含结束当月）", required = false) String endMonth,
            @ToolParam(description = "统计口径，必填，trend=趋势播放 / settlement=结算播放", required = true) String mode,
            @ToolParam(description = "业务线，可选，取值 0=其他 / 1=内容拓展 / 2=秀动发行 / 3=版权演出 / -1=未匹配", required = false) String bizLine,
            @ToolParam(description = "数据来源渠道id列表（仅TME体系4个值），可选，多个用逗号分隔：86=TME整体, 87=QQ音乐, 88=酷我音乐, 89=酷狗音乐；传其他渠道ID无效", required = false) String source,
            @ToolParam(description = "歌曲发行年份类型，可选，取值 all=全部 / 0=当年入库 / -1=当年之前入库", required = false) String songReleaseYearType,
            @ToolParam(description = "CP入库年份，可选", required = false) Integer cpImportYear,
            @ToolParam(description = "子CP ID，可选，填了则必须同时填cp_id", required = false) Integer subCpId,
            @ToolParam(description = "父CP ID，可选", required = false) Integer cpId,
            @ToolParam(description = "表格页签，可选，取值 song=歌曲 / cp=CP", required = false) String tableTab,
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

    @Tool(description = "【版权KPI·歌曲维度·分页表格】查询版权中心KPI歌曲表格数据，返回按筛选与排序条件分页的歌曲明细（接口返回分页结构，数据在 data.list）。"
            + "当用户想看版权中心KPI歌曲维度的明细表格时使用。"
            + "参数：start_month（起始月份，格式YYYY-MM，如2026-01，可选）、end_month（结束月份，格式YYYY-MM，如2026-06，可选，统计区间含结束当月）、"
            + "mode（统计口径，必填，trend=趋势播放 / settlement=结算播放）、biz_line（业务线，可选，取值 0=其他 / 1=内容拓展 / "
            + "2=秀动发行 / 3=版权演出 / -1=未匹配）、source（数据来源渠道id列表，可选：86=TME整体, 87=QQ音乐, 88=酷我音乐, 89=酷狗音乐）、"
            + "song_release_year_type（歌曲发行年份类型，可选，取值 all=全部 / 0=当年入库 / -1=当年之前入库）、"
            + "cp_import_year（CP入库年份，可选）、sub_cp_id（子CP ID，可选，填了则必须同时填cp_id）、"
            + "cp_id（父CP ID，可选）、table_tab（表格页签，可选，取值 song=歌曲 / cp=CP）、"
            + "sort_fields（排序字段，逗号分隔，可选）、sort_orders（排序方向，逗号分隔，可选）、"
            + "page_num（页码，可选，默认1）、page_size（每页条数，可选，默认20）。"
            + "返回：分页列表(data.list/total)")
    public String songTable(
            @ToolParam(description = "起始月份，格式YYYY-MM，如2026-01，可选", required = false) String startMonth,
            @ToolParam(description = "结束月份，格式YYYY-MM，如2026-06，可选（统计区间含结束当月）", required = false) String endMonth,
            @ToolParam(description = "统计口径，必填，trend=趋势播放 / settlement=结算播放", required = true) String mode,
            @ToolParam(description = "业务线，可选，取值 0=其他 / 1=内容拓展 / 2=秀动发行 / 3=版权演出 / -1=未匹配", required = false) String bizLine,
            @ToolParam(description = "数据来源渠道id列表（仅TME体系4个值），可选，多个用逗号分隔：86=TME整体, 87=QQ音乐, 88=酷我音乐, 89=酷狗音乐；传其他渠道ID无效", required = false) String source,
            @ToolParam(description = "歌曲发行年份类型，可选，取值 all=全部 / 0=当年入库 / -1=当年之前入库", required = false) String songReleaseYearType,
            @ToolParam(description = "CP入库年份，可选", required = false) Integer cpImportYear,
            @ToolParam(description = "子CP ID，可选，填了则必须同时填cp_id", required = false) Integer subCpId,
            @ToolParam(description = "父CP ID，可选", required = false) Integer cpId,
            @ToolParam(description = "表格页签，可选，取值 song=歌曲 / cp=CP", required = false) String tableTab,
            @ToolParam(description = "排序字段，逗号分隔，如play_count,owner_count，可选", required = false) String sortFields,
            @ToolParam(description = "排序方向，逗号分隔，如desc,asc，可选", required = false) String sortOrders,
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认20，最大500", required = false) Integer pageSize) {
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

    @Tool(description = "【版权KPI·CP维度·分页表格】查询版权中心KPI CP表格数据，返回按筛选与排序条件分页的CP明细（接口返回分页结构，数据在 data.list）。"
            + "当用户想看版权中心KPI CP维度的明细表格时使用。"
            + "参数：start_month（起始月份，格式YYYY-MM，如2026-01，可选）、end_month（结束月份，格式YYYY-MM，如2026-06，可选，统计区间含结束当月）、"
            + "mode（统计口径，必填，trend=趋势播放 / settlement=结算播放）、biz_line（业务线，可选，取值 0=其他 / 1=内容拓展 / "
            + "2=秀动发行 / 3=版权演出 / -1=未匹配）、source（数据来源渠道id列表，可选：86=TME整体, 87=QQ音乐, 88=酷我音乐, 89=酷狗音乐）、"
            + "song_release_year_type（歌曲发行年份类型，可选，取值 all=全部 / 0=当年入库 / -1=当年之前入库）、"
            + "cp_import_year（CP入库年份，可选）、sub_cp_id（子CP ID，可选，填了则必须同时填cp_id）、"
            + "cp_id（父CP ID，可选）、table_tab（表格页签，可选，取值 song=歌曲 / cp=CP）、"
            + "sort_fields（排序字段，逗号分隔，可选）、sort_orders（排序方向，逗号分隔，可选）、"
            + "page_num（页码，可选，默认1）、page_size（每页条数，可选，默认20）。"
            + "返回：分页列表(data.list/total)")
    public String cpTable(
            @ToolParam(description = "起始月份，格式YYYY-MM，如2026-01，可选", required = false) String startMonth,
            @ToolParam(description = "结束月份，格式YYYY-MM，如2026-06，可选（统计区间含结束当月）", required = false) String endMonth,
            @ToolParam(description = "统计口径，必填，trend=趋势播放 / settlement=结算播放", required = true) String mode,
            @ToolParam(description = "业务线，可选，取值 0=其他 / 1=内容拓展 / 2=秀动发行 / 3=版权演出 / -1=未匹配", required = false) String bizLine,
            @ToolParam(description = "数据来源渠道id列表（仅TME体系4个值），可选，多个用逗号分隔：86=TME整体, 87=QQ音乐, 88=酷我音乐, 89=酷狗音乐；传其他渠道ID无效", required = false) String source,
            @ToolParam(description = "歌曲发行年份类型，可选，取值 all=全部 / 0=当年入库 / -1=当年之前入库", required = false) String songReleaseYearType,
            @ToolParam(description = "CP入库年份，可选", required = false) Integer cpImportYear,
            @ToolParam(description = "子CP ID，可选，填了则必须同时填cp_id", required = false) Integer subCpId,
            @ToolParam(description = "父CP ID，可选", required = false) Integer cpId,
            @ToolParam(description = "表格页签，可选，取值 song=歌曲 / cp=CP", required = false) String tableTab,
            @ToolParam(description = "排序字段，逗号分隔，如play_count,owner_count，可选", required = false) String sortFields,
            @ToolParam(description = "排序方向，逗号分隔，如desc,asc，可选", required = false) String sortOrders,
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认20，最大500", required = false) Integer pageSize) {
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

    @Tool(description = "【版权KPI·导出·二进制文件·不建议调用】导出版权中心KPI详情数据，按筛选条件生成导出结果。"
            + "注意：对应后端接口为 GET /detail/export，返回二进制 xlsx 文件下载（HttpServletResponse 写出），"
            + "并非 JSON 数据，不适合 MCP 工具直接解析展示，本方法仅保留作说明，不建议对外调用。"
            + "参数：start_month（起始月份，格式YYYY-MM，如2026-01，可选）、end_month（结束月份，格式YYYY-MM，如2026-06，可选，统计区间含结束当月）、"
            + "mode（统计口径，必填，trend=趋势播放 / settlement=结算播放）、biz_line（业务线，可选，取值 0=其他 / 1=内容拓展 / "
            + "2=秀动发行 / 3=版权演出 / -1=未匹配）、source（数据来源渠道id列表，可选：86=TME整体, 87=QQ音乐, 88=酷我音乐, 89=酷狗音乐）、"
            + "song_release_year_type（歌曲发行年份类型，可选，取值 all=全部 / 0=当年入库 / -1=当年之前入库）、"
            + "cp_import_year（CP入库年份，可选）、sub_cp_id（子CP ID，可选，填了则必须同时填cp_id）、"
            + "cp_id（父CP ID，可选）、table_tab（表格页签，可选，取值 song=歌曲 / cp=CP）。"
            + "返回：二进制 xlsx 文件（非 JSON）")
    public String exportDetail(
            @ToolParam(description = "起始月份，格式YYYY-MM，如2026-01，可选", required = false) String startMonth,
            @ToolParam(description = "结束月份，格式YYYY-MM，如2026-06，可选（统计区间含结束当月）", required = false) String endMonth,
            @ToolParam(description = "统计口径，必填，trend=趋势播放 / settlement=结算播放", required = true) String mode,
            @ToolParam(description = "业务线，可选，取值 0=其他 / 1=内容拓展 / 2=秀动发行 / 3=版权演出 / -1=未匹配", required = false) String bizLine,
            @ToolParam(description = "数据来源渠道id列表（仅TME体系4个值），可选，多个用逗号分隔：86=TME整体, 87=QQ音乐, 88=酷我音乐, 89=酷狗音乐；传其他渠道ID无效", required = false) String source,
            @ToolParam(description = "歌曲发行年份类型，可选，取值 all=全部 / 0=当年入库 / -1=当年之前入库", required = false) String songReleaseYearType,
            @ToolParam(description = "CP入库年份，可选", required = false) Integer cpImportYear,
            @ToolParam(description = "子CP ID，可选，填了则必须同时填cp_id", required = false) Integer subCpId,
            @ToolParam(description = "父CP ID，可选", required = false) Integer cpId,
            @ToolParam(description = "表格页签，可选，取值 song=歌曲 / cp=CP", required = false) String tableTab) {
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

    @Tool(description = "【版权KPI·业务详情·平台矩阵】查询版权中心KPI业务详情矩阵数据，返回按年份、模式、来源划分的业务矩阵（各业务指标按平台拆分）。"
            + "当用户想看版权中心KPI业务详情的矩阵全貌时使用。"
            + "参数：year（年份，如2026，必填）、mode（统计口径，必填，取值 trend=趋势播放 / settlement=结算播放）、"
            + "source（数据来源渠道id列表，必填：86=TME整体, 87=QQ音乐, 88=酷我音乐, 89=酷狗音乐）。"
            + "返回：矩阵结构（非分页）")
    public String bizDetailMatrix(
            @ToolParam(description = "年份，如2026", required = true) Integer year,
            @ToolParam(description = "统计口径，取值 trend=趋势播放 / settlement=结算播放", required = true) String mode,
            @ToolParam(description = "数据来源渠道id列表（仅TME体系4个值），多个用逗号分隔：86=TME整体, 87=QQ音乐, 88=酷我音乐, 89=酷狗音乐，必填", required = true) String source) {
        Map<String, String> params = params();
        params.put("year", String.valueOf(year));
        params.put("mode", mode);
        params.put("source", source);
        return executeGet("bizDetailMatrix",
                "/backend/copyright-kpi/center-kpi/biz-detail/matrix", params);
    }

    @Tool(description = "【版权KPI·市场份额分布】查询版权中心KPI市场份额数据，返回按年份、模式、平台划分的市场份额（各指标月度累计份额分布）。"
            + "当用户想看版权中心KPI市场份额分布时使用。"
            + "参数：year（年份，如2026，可选，不传默认当前年）、mode（统计口径，可选，取值 trend=趋势播放 / settlement=结算播放）、"
            + "platform（平台，可选，取值 tme/netease/qishui）。"
            + "返回：份额分布")
    public String marketShare(
            @ToolParam(description = "年份，如2026，可选，不传默认当前年", required = false) Integer year,
            @ToolParam(description = "统计口径，可选，取值 trend=趋势播放 / settlement=结算播放", required = false) String mode,
            @ToolParam(description = "平台，可选，取值 tme/netease/qishui", required = false) String platform) {
        Map<String, String> params = params();
        putIfNotNull(params, "year", year);
        putIfNotNull(params, "mode", mode);
        putIfNotNull(params, "platform", platform);
        return executeGet("marketShare",
                "/backend/copyright-kpi/center-kpi/biz-detail/market-share", params);
    }

    @Tool(description = "【版权KPI·TME日播趋势】查询TME日播趋势，固定趋势口径，按日展示六类型占TME大盘的份额。"
            + "当用户想看六类型（如新歌/老歌等版权类型）每日在TME播放大盘中的占比走势时使用。"
            + "参数：start_date（起始日期yyyy-MM-dd，必填）、end_date（结束日期yyyy-MM-dd，必填）。"
            + "返回：按日的六类型占TME大盘份额序列")
    public String tmeDailyTrend(
            @ToolParam(description = "起始日期，格式yyyy-MM-dd", required = true) String startDate,
            @ToolParam(description = "结束日期，格式yyyy-MM-dd", required = true) String endDate) {
        Map<String, String> params = params();
        params.put("start_date", startDate);
        params.put("end_date", endDate);
        return executeGet("tmeDailyTrend",
                "/backend/copyright-kpi/center-kpi/biz-detail/tme-daily-trend", params);
    }

    @Tool(description = "【版权KPI·TME付费用户播放占比】查询TME付费用户播放占比趋势，固定口径，按日展示六类型付费用户播放占TME付费用户播放大盘的份额。"
            + "当用户想看六类型在付费用户播放中的占比走势时使用。"
            + "参数：start_date（起始日期yyyy-MM-dd，必填）、end_date（结束日期yyyy-MM-dd，必填，最早可选日期可先用 tmePayUserMinDate 查询）。"
            + "返回：按日的六类型付费用户播放占比序列")
    public String tmePayUserDailyTrend(
            @ToolParam(description = "起始日期，格式yyyy-MM-dd", required = true) String startDate,
            @ToolParam(description = "结束日期，格式yyyy-MM-dd", required = true) String endDate) {
        Map<String, String> params = params();
        params.put("start_date", startDate);
        params.put("end_date", endDate);
        return executeGet("tmePayUserDailyTrend",
                "/backend/copyright-kpi/center-kpi/biz-detail/tme-pay-user-daily-trend", params);
    }

    @Tool(description = "【版权KPI·TME付费数据最早日期】查询TME付费用户播放数据的最早日期。"
            + "当用户使用 tmePayUserDailyTrend 前，需要确定起始日期可选的最小值时使用。无参数。"
            + "返回：最早可用日期")
    public String tmePayUserMinDate() {
        return executeGet("tmePayUserMinDate",
                "/backend/copyright-kpi/center-kpi/biz-detail/tme-pay-user-min-date", params());
    }
}
