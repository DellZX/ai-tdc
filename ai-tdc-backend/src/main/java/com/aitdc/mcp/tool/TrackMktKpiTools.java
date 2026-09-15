package com.aitdc.mcp.tool;

import java.util.HashMap;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.client.TdcApiClient;
import com.aitdc.service.mcp.McpToolLogService;

/**
 * 歌曲营销 KPI 工具集。
 * 对应 center-data 后端 /center-data/backend/track-mkt-kpi/* 系列接口，
 * 覆盖新歌营销（new/）与老歌营销（old/）的 KPI 数据查询、完成度查询、
 * 歌曲详情、管理列表、按 asset_id 查询/新增/编辑/删除、营销账号明细上传与查询，
 * 以及第三方歌曲与部门列表等通用查询能力。
 *
 * <p>URL 拼接规则：base-url 已含 /center-data 前缀（见 application-local.yml），
 * 工具方法路径用 /backend/track-mkt-kpi/xxx 即可。</p>
 *
 * <p>参数名约定：Java 形参使用 camelCase（如 platId），
 * 放入 params Map 时使用 snake_case（如 plat_id），
 * 与 center-data Controller 的 @RequestParam(name=...) 完全一致。</p>
 *
 * <p>说明：导出 Excel（export-*）类接口直接写 HttpServletResponse 输出流，
 * 返回二进制 xlsx 内容不适合 MCP 工具调用，本工具集不纳入；如需导出，
 * 请提示用户在 center-data 后台页面操作。</p>
 *
 * @author ai-tdc
 * @date 2026-08-04
 */
@Component
public class TrackMktKpiTools extends BaseTdcTools {

    public TrackMktKpiTools(TdcApiClient tdcApiClient, McpToolLogService mcpToolLogService) {
        super(tdcApiClient, mcpToolLogService);
    }

    // ==================== 新歌营销 KPI 数据查询 ====================

    @Tool(description = "【新歌营销·曲目级·按年份查KPI数据列表】查询新歌营销指定年份、某平台/部门的 KPI 数据列表（含歌曲与各项KPI指标）。"
            + "当用户想查看指定年份某平台/部门的新歌营销 KPI 数据时使用。"
            + "参数：year（年份，如2026，必填）、plat_id（平台ID-内部平台编号，必填，枚举见 platId 参数说明）、"
            + "track_name（歌曲名，可选）、dept_id（部门ID，可选）。返回：集合列表（非分页）")
    public String queryNewTrackMktKpiYearData(
            @ToolParam(description = "数据年份，如 2026") Integer year,
            @ToolParam(description = "平台ID（必填）。" + BaseTdcTools.PLAT_INTERNAL_ENUM
                    + " 本模块仅识别 43=TME腾讯音乐, 3=网易云音乐, 1=QQ音乐, 8=酷我音乐, 9=酷狗音乐, 42=汽水音乐，传其他值（如86/112）将被忽略并返回全部平台数据") Integer platId,
            @ToolParam(description = "歌曲名关键词，模糊匹配（忽略大小写），可选", required = false) String trackName,
            @ToolParam(description = "部门ID（可选值见 queryTrackMktKpiDept 部门下拉列表），可选", required = false) Integer deptId) {
        Map<String, String> params = params();
        params.put("year", String.valueOf(year));
        params.put("plat_id", String.valueOf(platId));
        putIfNotNull(params, "track_name", trackName);
        putIfNotNull(params, "dept_id", deptId);
        return executeGet("queryNewTrackMktKpiYearData",
                "/backend/track-mkt-kpi/new/query-year-data", params);
    }

    @Tool(description = "【新歌营销·曲目级·不分年份查KPI数据列表】查询新歌营销某平台整体统计的 KPI 数据列表（不限定年份）。"
            + "参数：plat_id（平台ID-内部平台编号，必填，枚举见 platId 参数说明）、track_name（歌曲名，可选）、dept_id（部门ID，可选）。返回：集合列表（非分页）")
    public String queryNewTrackMktKpiData(
            @ToolParam(description = "平台ID（必填）。" + BaseTdcTools.PLAT_INTERNAL_ENUM
                    + " 本模块仅识别 43=TME腾讯音乐, 3=网易云音乐, 1=QQ音乐, 8=酷我音乐, 9=酷狗音乐, 42=汽水音乐，传其他值（如86/112）将被忽略并返回全部平台数据") Integer platId,
            @ToolParam(description = "歌曲名关键词，模糊匹配（忽略大小写），可选", required = false) String trackName,
            @ToolParam(description = "部门ID（可选值见 queryTrackMktKpiDept 部门下拉列表），可选", required = false) Integer deptId) {
        Map<String, String> params = params();
        params.put("plat_id", String.valueOf(platId));
        putIfNotNull(params, "track_name", trackName);
        putIfNotNull(params, "dept_id", deptId);
        return executeGet("queryNewTrackMktKpiData", "/backend/track-mkt-kpi/new/query-data", params);
    }

    @Tool(description = "【新歌营销·曲目级·按年份查KPI完成度进度】查询新歌营销指定年份的 KPI 完成度进度数据（含进度比例等汇总统计）。"
            + "当用户想查看年度完成度进度（含进度比例等）时使用。"
            + "参数：year（年份，必填）、plat_id（平台ID-内部平台编号，必填，枚举见 platId 参数说明）、"
            + "track_name（可选）、dept_id（可选）。返回：汇总统计")
    public String queryNewTrackMktKpiYearProg(
            @ToolParam(description = "数据年份，如 2026") Integer year,
            @ToolParam(description = "平台ID（必填）。" + BaseTdcTools.PLAT_INTERNAL_ENUM
                    + " 本模块仅识别 43=TME腾讯音乐, 3=网易云音乐, 1=QQ音乐, 8=酷我音乐, 9=酷狗音乐, 42=汽水音乐，传其他值（如86/112）将被忽略并返回全部平台数据") Integer platId,
            @ToolParam(description = "歌曲名关键词，模糊匹配（忽略大小写），可选", required = false) String trackName,
            @ToolParam(description = "部门ID（可选值见 queryTrackMktKpiDept 部门下拉列表），可选", required = false) Integer deptId) {
        Map<String, String> params = params();
        params.put("year", String.valueOf(year));
        params.put("plat_id", String.valueOf(platId));
        putIfNotNull(params, "track_name", trackName);
        putIfNotNull(params, "dept_id", deptId);
        return executeGet("queryNewTrackMktKpiYearProg",
                "/backend/track-mkt-kpi/new/query-year-prog", params);
    }

    @Tool(description = "【新歌营销·曲目级·不分年份查KPI完成度进度】查询新歌营销 KPI 完成度进度数据（不限定年份）。"
            + "参数：plat_id（平台ID-内部平台编号，必填，枚举见 platId 参数说明）、track_name（可选）、dept_id（可选）。返回：汇总统计")
    public String queryNewTrackMktKpiProg(
            @ToolParam(description = "平台ID（必填）。" + BaseTdcTools.PLAT_INTERNAL_ENUM
                    + " 本模块仅识别 43=TME腾讯音乐, 3=网易云音乐, 1=QQ音乐, 8=酷我音乐, 9=酷狗音乐, 42=汽水音乐，传其他值（如86/112）将被忽略并返回全部平台数据") Integer platId,
            @ToolParam(description = "歌曲名关键词，模糊匹配（忽略大小写），可选", required = false) String trackName,
            @ToolParam(description = "部门ID（可选值见 queryTrackMktKpiDept 部门下拉列表），可选", required = false) Integer deptId) {
        Map<String, String> params = params();
        params.put("plat_id", String.valueOf(platId));
        putIfNotNull(params, "track_name", trackName);
        putIfNotNull(params, "dept_id", deptId);
        return executeGet("queryNewTrackMktKpiProg", "/backend/track-mkt-kpi/new/query-prog", params);
    }

    // ==================== 新歌营销 KPI 详情 ====================

    @Tool(description = "【新歌营销·单曲目·按年份查KPI详情】获取新歌营销某年度的歌曲 KPI 详情。"
            + "当用户想查看某首歌在某平台某年的 KPI 详情时使用。"
            + "参数：year（年份，必填）、plat_id（平台ID-内部平台编号，必填，枚举见 platId 参数说明）、asset_id（歌曲资产ID，必填）。返回：单条详情")
    public String getNewTrackMktKpiYearDetail(
            @ToolParam(description = "数据年份，如 2026") Integer year,
            @ToolParam(description = "平台ID（必填）。" + BaseTdcTools.PLAT_INTERNAL_ENUM
                    + " 本模块仅识别 43=TME腾讯音乐, 3=网易云音乐, 1=QQ音乐, 8=酷我音乐, 9=酷狗音乐, 42=汽水音乐，传其他值（如86/112）将被忽略并返回全部平台数据") Integer platId,
            @ToolParam(description = "歌曲资产ID（字符串，非数字），asset_id（必填）") String assetId) {
        Map<String, String> params = params();
        params.put("year", String.valueOf(year));
        params.put("plat_id", String.valueOf(platId));
        params.put("asset_id", assetId);
        return executeGet("getNewTrackMktKpiYearDetail",
                "/backend/track-mkt-kpi/new/get-year-detail", params);
    }

    @Tool(description = "【新歌营销·单曲目·按idx序号查KPI明细】获取新歌营销歌曲在某平台的某一条 KPI 明细（按 idx 序号定位，非按年份）。"
            + "参数：plat_id（平台ID-内部平台编号，必填，枚举见 platId 参数说明）、asset_id（歌曲资产ID，必填）、"
            + "idx（明细索引，必填）。返回：单条明细")
    public String getNewTrackMktKpiDetail(
            @ToolParam(description = "平台ID（必填）。" + BaseTdcTools.PLAT_INTERNAL_ENUM
                    + " 本模块仅识别 43=TME腾讯音乐, 3=网易云音乐, 1=QQ音乐, 8=酷我音乐, 9=酷狗音乐, 42=汽水音乐，传其他值（如86/112）将被忽略并返回全部平台数据") Integer platId,
            @ToolParam(description = "歌曲资产ID（字符串，非数字），asset_id（必填）") String assetId,
            @ToolParam(description = "明细索引 idx（必填，第几条营销明细，从1开始的序号）") Integer idx) {
        Map<String, String> params = params();
        params.put("plat_id", String.valueOf(platId));
        params.put("asset_id", assetId);
        params.put("idx", String.valueOf(idx));
        return executeGet("getNewTrackMktKpiDetail", "/backend/track-mkt-kpi/new/get-detail", params);
    }

    @Tool(description = "【新歌营销·单曲目·查营销日期范围数量】获取新歌营销歌曲的营销日期范围数量统计。"
            + "参数：asset_id（歌曲资产ID，必填）。返回：汇总数值")
    public String getNewTrackMktDateRangeCnt(
            @ToolParam(description = "歌曲资产ID（字符串，非数字），asset_id（必填）") String assetId) {
        Map<String, String> params = params();
        params.put("asset_id", assetId);
        return executeGet("getNewTrackMktDateRangeCnt",
                "/backend/track-mkt-kpi/new/get-mkt-date-range-cnt", params);
    }

    // ==================== 新歌营销 KPI 管理与维护 ====================

    @Tool(description = "【新歌营销·曲目级·管理视图查KPI列表】查询新歌营销某年度的 KPI 管理列表（可管理/编辑视图）。"
            + "当用户想看可管理/编辑的新歌营销 KPI 列表时使用。"
            + "参数：year（年份，必填）、plat_id（平台ID-内部平台编号，必填，枚举见 platId 参数说明）、"
            + "track_name（可选）、dept_id（可选）。返回：集合列表（非分页）")
    public String queryNewTrackMktKpiMgt(
            @ToolParam(description = "数据年份，如 2026") Integer year,
            @ToolParam(description = "平台ID（必填）。" + BaseTdcTools.PLAT_INTERNAL_ENUM
                    + " 本模块仅识别 43=TME腾讯音乐, 3=网易云音乐, 1=QQ音乐, 8=酷我音乐, 9=酷狗音乐, 42=汽水音乐，传其他值（如86/112）将被忽略并返回全部平台数据") Integer platId,
            @ToolParam(description = "歌曲名关键词，模糊匹配（忽略大小写），可选", required = false) String trackName,
            @ToolParam(description = "部门ID（可选值见 queryTrackMktKpiDept 部门下拉列表），可选", required = false) Integer deptId) {
        Map<String, String> params = params();
        params.put("year", String.valueOf(year));
        params.put("plat_id", String.valueOf(platId));
        putIfNotNull(params, "track_name", trackName);
        putIfNotNull(params, "dept_id", deptId);
        return executeGet("queryNewTrackMktKpiMgt", "/backend/track-mkt-kpi/new/query-mgt", params);
    }

    @Tool(description = "【新歌营销·单曲目·按asset_id查单条KPI记录】按 asset_id 查询新歌营销 KPI 单条记录。"
            + "参数：asset_id（歌曲资产ID，必填）、year（年份，必填）。返回：单条记录")
    public String getNewTrackMktKpiByAssetId(
            @ToolParam(description = "歌曲资产ID（字符串，非数字），asset_id（必填）") String assetId,
            @ToolParam(description = "数据年份，如 2026") Integer year) {
        Map<String, String> params = params();
        params.put("asset_id", assetId);
        params.put("year", String.valueOf(year));
        return executeGet("getNewTrackMktKpiByAssetId",
                "/backend/track-mkt-kpi/new/get-by-asset-id", params);
    }

    @Tool(description = "【新歌营销·单曲目·按asset_id查基础信息】按 asset_id 查询新歌营销基础信息（不含 KPI）。"
            + "参数：asset_id（歌曲资产ID，必填）。返回：单条记录")
    public String getNewTrackMktByAssetId(
            @ToolParam(description = "歌曲资产ID（字符串，非数字），asset_id（必填）") String assetId) {
        Map<String, String> params = params();
        params.put("asset_id", assetId);
        return executeGet("getNewTrackMktByAssetId",
                "/backend/track-mkt-kpi/new/get-track-mkt-by-asset-id", params);
    }

    @Tool(description = "【新歌营销·写入·新增KPI记录】新增新歌营销 KPI 记录（POST /new）。"
            + "当用户想为某首歌添加新歌营销 KPI 时使用（填 promo_cost 需 mkt_kpi:promo_cost:add 权限）。"
            + "参数：asset_id（歌曲资产ID，字符串，必填）、plat_track_arr（平台-曲目数组，必填，元素结构 {plat_id:number, third_id_arr:string[]}，plat_id 为" + BaseTdcTools.PLAT_INTERNAL_ENUM
                    + " 本模块仅识别 43/3/1/8/9/42）、"
            + "mkt_date（营销日期，必填，格式 yyyy-MM-dd）、year（年份，如2026，必填）、"
            + "promo_cost（推广费用，可选，需权限）")
    public String addNewTrackMktKpi(
            @ToolParam(description = "歌曲资产ID（字符串，非数字），asset_id（必填）") String assetId,
            @ToolParam(description = "平台-曲目数组，plat_track_arr（必填），每个元素结构为 {plat_id:number, third_id_arr:string[]}") Object platTrackArr,
            @ToolParam(description = "营销日期，mkt_date（必填），格式 yyyy-MM-dd") String mktDate,
            @ToolParam(description = "数据年份，如 2026") Integer year,
            @ToolParam(description = "推广费用，promo_cost，可选（需权限）", required = false) java.math.BigDecimal promoCost) {
        Map<String, Object> body = new HashMap<>();
        body.put("asset_id", assetId);
        body.put("plat_track_arr", platTrackArr);
        body.put("mkt_date", mktDate);
        body.put("year", year);
        if (promoCost != null) {
            body.put("promo_cost", promoCost);
        }
        return executePost("addNewTrackMktKpi", "/backend/track-mkt-kpi/new", body);
    }

    @Tool(description = "【新歌营销·写入·按asset_id编辑KPI记录】按 asset_id 编辑新歌营销 KPI 记录（PUT /new/edit-by-asset-id）。"
            + "当用户想修改某首歌的平台曲目、营销日期、推广费用时使用（修改 promo_cost 需 mkt_kpi:promo_cost:edit 权限）。"
            + "参数：asset_id（歌曲资产ID，字符串，必填）、plat_track_arr（平台-曲目数组，必填，元素结构 {plat_id:number, third_id_arr:string[]}）、"
            + "mkt_date_arr（营销日期数组，必填，元素格式 yyyy-MM-dd）、year（年份，必填）、"
            + "promo_cost（推广费用，可选，需权限）")
    public String editNewTrackMktKpiByAssetId(
            @ToolParam(description = "歌曲资产ID（字符串，非数字），asset_id（必填）") String assetId,
            @ToolParam(description = "平台-曲目数组，plat_track_arr（必填），每个元素结构为 {plat_id:number, third_id_arr:string[]}", required = true) Object platTrackArr,
            @ToolParam(description = "营销日期数组，mkt_date_arr（必填），元素格式 yyyy-MM-dd", required = true) Object mktDateArr,
            @ToolParam(description = "数据年份，如 2026") Integer year,
            @ToolParam(description = "推广费用，promo_cost，可选（需权限）", required = false) java.math.BigDecimal promoCost) {
        Map<String, Object> body = new HashMap<>();
        body.put("asset_id", assetId);
        if (platTrackArr != null) {
            body.put("plat_track_arr", platTrackArr);
        }
        if (mktDateArr != null) {
            body.put("mkt_date_arr", mktDateArr);
        }
        body.put("year", year);
        if (promoCost != null) {
            body.put("promo_cost", promoCost);
        }
        return executePut("editNewTrackMktKpiByAssetId",
                "/backend/track-mkt-kpi/new/edit-by-asset-id", body);
    }

    @Tool(description = "【新歌营销·写入·按asset_id数组批量删除KPI记录】按 asset_id 数组批量删除新歌营销 KPI 记录。"
            + "参数：asset_id_arr（歌曲资产ID数组，必填）")
    public String removeNewTrackMktKpiByAssetIdArr(
            @ToolParam(description = "歌曲资产ID数组，asset_id_arr（必填）") Object assetIdArr) {
        Map<String, Object> body = new HashMap<>();
        body.put("asset_id_arr", assetIdArr);
        return executeDelete("removeNewTrackMktKpiByAssetIdArr",
                "/backend/track-mkt-kpi/new/remove-by-asset-id-arr", body);
    }

    // ==================== 新歌营销账号明细 ====================

    @Tool(description = "【新歌营销·单曲目·查账号明细数据】查询新歌营销歌曲的账号明细数据。"
            + "参数：asset_id（歌曲资产ID，必填）。返回：集合列表（非分页）")
    public String queryNewTrackMktAcctDetail(
            @ToolParam(description = "歌曲资产ID（字符串，非数字），asset_id（必填）") String assetId) {
        Map<String, String> params = params();
        params.put("asset_id", assetId);
        return executeGet("queryNewTrackMktAcctDetail",
                "/backend/track-mkt-kpi/new/query-acct-detail", params);
    }

    @Tool(description = "【新歌营销·写入·删除账号明细数据】删除新歌营销歌曲的账号明细数据。"
            + "参数：asset_id（歌曲资产ID，必填）")
    public String removeNewTrackMktAcctDetail(
            @ToolParam(description = "歌曲资产ID（字符串，非数字），asset_id（必填）") String assetId) {
        Map<String, Object> body = new HashMap<>();
        body.put("asset_id", assetId);
        return executeDelete("removeNewTrackMktAcctDetail",
                "/backend/track-mkt-kpi/new/remove-acct-detail", body);
    }

    // ==================== 老歌营销 KPI 数据查询 ====================

    @Tool(description = "【老歌营销·曲目级·按年份查KPI数据列表】查询老歌营销指定年份、某平台/部门的 KPI 数据列表（含歌曲与各项KPI指标）。"
            + "当用户想查看指定年份某平台/部门的老歌营销 KPI 数据时使用。"
            + "参数：year（年份，如2026，必填）、plat_id（平台ID-内部平台编号，必填，枚举见 platId 参数说明）、"
            + "track_name（歌曲名，可选）、dept_id（部门ID，可选）。返回：集合列表（非分页）")
    public String queryOldTrackMktKpiYearData(
            @ToolParam(description = "数据年份，如 2026") Integer year,
            @ToolParam(description = "平台ID（必填）。" + BaseTdcTools.PLAT_INTERNAL_ENUM
                    + " 本模块仅识别 43=TME腾讯音乐, 3=网易云音乐, 1=QQ音乐, 8=酷我音乐, 9=酷狗音乐, 42=汽水音乐，传其他值（如86/112）将被忽略并返回全部平台数据") Integer platId,
            @ToolParam(description = "歌曲名关键词，模糊匹配（忽略大小写），可选", required = false) String trackName,
            @ToolParam(description = "部门ID（可选值见 queryTrackMktKpiDept 部门下拉列表），可选", required = false) Integer deptId) {
        Map<String, String> params = params();
        params.put("year", String.valueOf(year));
        params.put("plat_id", String.valueOf(platId));
        putIfNotNull(params, "track_name", trackName);
        putIfNotNull(params, "dept_id", deptId);
        return executeGet("queryOldTrackMktKpiYearData",
                "/backend/track-mkt-kpi/old/query-year-data", params);
    }

    @Tool(description = "【老歌营销·曲目级·不分年份查KPI数据列表】查询老歌营销某平台整体统计的 KPI 数据列表（不限定年份）。"
            + "参数：plat_id（平台ID-内部平台编号，必填，枚举见 platId 参数说明）、track_name（歌曲名，可选）、dept_id（部门ID，可选）。返回：集合列表（非分页）")
    public String queryOldTrackMktKpiData(
            @ToolParam(description = "平台ID（必填）。" + BaseTdcTools.PLAT_INTERNAL_ENUM
                    + " 本模块仅识别 43=TME腾讯音乐, 3=网易云音乐, 1=QQ音乐, 8=酷我音乐, 9=酷狗音乐, 42=汽水音乐，传其他值（如86/112）将被忽略并返回全部平台数据") Integer platId,
            @ToolParam(description = "歌曲名关键词，模糊匹配（忽略大小写），可选", required = false) String trackName,
            @ToolParam(description = "部门ID（可选值见 queryTrackMktKpiDept 部门下拉列表），可选", required = false) Integer deptId) {
        Map<String, String> params = params();
        params.put("plat_id", String.valueOf(platId));
        putIfNotNull(params, "track_name", trackName);
        putIfNotNull(params, "dept_id", deptId);
        return executeGet("queryOldTrackMktKpiData", "/backend/track-mkt-kpi/old/query-data", params);
    }

    @Tool(description = "【老歌营销·曲目级·按年份查KPI完成度进度】查询老歌营销指定年份的 KPI 完成度进度数据（含进度比例等汇总统计）。"
            + "当用户想查看年度完成度进度（含进度比例等）时使用。"
            + "参数：year（年份，必填）、plat_id（平台ID-内部平台编号，必填，枚举见 platId 参数说明）、"
            + "track_name（可选）、dept_id（可选）。返回：汇总统计")
    public String getOldTrackMktKpiYearProg(
            @ToolParam(description = "数据年份，如 2026") Integer year,
            @ToolParam(description = "平台ID（必填）。" + BaseTdcTools.PLAT_INTERNAL_ENUM
                    + " 本模块仅识别 43=TME腾讯音乐, 3=网易云音乐, 1=QQ音乐, 8=酷我音乐, 9=酷狗音乐, 42=汽水音乐，传其他值（如86/112）将被忽略并返回全部平台数据") Integer platId,
            @ToolParam(description = "歌曲名关键词，模糊匹配（忽略大小写），可选", required = false) String trackName,
            @ToolParam(description = "部门ID（可选值见 queryTrackMktKpiDept 部门下拉列表），可选", required = false) Integer deptId) {
        Map<String, String> params = params();
        params.put("year", String.valueOf(year));
        params.put("plat_id", String.valueOf(platId));
        putIfNotNull(params, "track_name", trackName);
        putIfNotNull(params, "dept_id", deptId);
        return executeGet("getOldTrackMktKpiYearProg",
                "/backend/track-mkt-kpi/old/query-year-prog", params);
    }

    @Tool(description = "【老歌营销·曲目级·不分年份查KPI完成度进度】查询老歌营销 KPI 完成度进度数据（不限定年份）。"
            + "参数：plat_id（平台ID-内部平台编号，必填，枚举见 platId 参数说明）、track_name（可选）、dept_id（可选）。返回：汇总统计")
    public String getOldTrackMktKpiProg(
            @ToolParam(description = "平台ID（必填）。" + BaseTdcTools.PLAT_INTERNAL_ENUM
                    + " 本模块仅识别 43=TME腾讯音乐, 3=网易云音乐, 1=QQ音乐, 8=酷我音乐, 9=酷狗音乐, 42=汽水音乐，传其他值（如86/112）将被忽略并返回全部平台数据") Integer platId,
            @ToolParam(description = "歌曲名关键词，模糊匹配（忽略大小写），可选", required = false) String trackName,
            @ToolParam(description = "部门ID（可选值见 queryTrackMktKpiDept 部门下拉列表），可选", required = false) Integer deptId) {
        Map<String, String> params = params();
        params.put("plat_id", String.valueOf(platId));
        putIfNotNull(params, "track_name", trackName);
        putIfNotNull(params, "dept_id", deptId);
        return executeGet("getOldTrackMktKpiProg", "/backend/track-mkt-kpi/old/query-prog", params);
    }

    // ==================== 老歌营销 KPI 详情 ====================

    @Tool(description = "【老歌营销·单曲目·按年份查KPI详情】获取老歌营销某年度的歌曲 KPI 详情。"
            + "当用户想查看某首歌在某平台某年的 KPI 详情时使用。"
            + "参数：year（年份，必填）、plat_id（平台ID-内部平台编号，必填，枚举见 platId 参数说明）、asset_id（歌曲资产ID，必填）。返回：单条详情")
    public String getOldTrackMktKpiYearDetail(
            @ToolParam(description = "数据年份，如 2026") Integer year,
            @ToolParam(description = "平台ID（必填）。" + BaseTdcTools.PLAT_INTERNAL_ENUM
                    + " 本模块仅识别 43=TME腾讯音乐, 3=网易云音乐, 1=QQ音乐, 8=酷我音乐, 9=酷狗音乐, 42=汽水音乐，传其他值（如86/112）将被忽略并返回全部平台数据") Integer platId,
            @ToolParam(description = "歌曲资产ID（字符串，非数字），asset_id（必填）") String assetId) {
        Map<String, String> params = params();
        params.put("year", String.valueOf(year));
        params.put("plat_id", String.valueOf(platId));
        params.put("asset_id", assetId);
        return executeGet("getOldTrackMktKpiYearDetail",
                "/backend/track-mkt-kpi/old/get-year-detail", params);
    }

    @Tool(description = "【老歌营销·单曲目·按idx序号查KPI明细】获取老歌营销歌曲在某平台的某一条 KPI 明细（按 idx 序号定位，非按年份）。"
            + "参数：plat_id（平台ID-内部平台编号，必填，枚举见 platId 参数说明）、asset_id（歌曲资产ID，必填）、"
            + "idx（明细索引，必填）。返回：单条明细")
    public String getOldTrackMktKpiDetail(
            @ToolParam(description = "平台ID（必填）。" + BaseTdcTools.PLAT_INTERNAL_ENUM
                    + " 本模块仅识别 43=TME腾讯音乐, 3=网易云音乐, 1=QQ音乐, 8=酷我音乐, 9=酷狗音乐, 42=汽水音乐，传其他值（如86/112）将被忽略并返回全部平台数据") Integer platId,
            @ToolParam(description = "歌曲资产ID（字符串，非数字），asset_id（必填）") String assetId,
            @ToolParam(description = "明细索引 idx（必填，第几条营销明细，从1开始的序号）") Integer idx) {
        Map<String, String> params = params();
        params.put("plat_id", String.valueOf(platId));
        params.put("asset_id", assetId);
        params.put("idx", String.valueOf(idx));
        return executeGet("getOldTrackMktKpiDetail", "/backend/track-mkt-kpi/old/get-detail", params);
    }

    @Tool(description = "【老歌营销·单曲目·查营销日期范围数量】获取老歌营销歌曲的营销日期范围数量统计。"
            + "参数：asset_id（歌曲资产ID，必填）。返回：汇总数值")
    public String getOldTrackMktDateRangeCnt(
            @ToolParam(description = "歌曲资产ID（字符串，非数字），asset_id（必填）") String assetId) {
        Map<String, String> params = params();
        params.put("asset_id", assetId);
        return executeGet("getOldTrackMktDateRangeCnt",
                "/backend/track-mkt-kpi/old/get-mkt-date-range-cnt", params);
    }

    // ==================== 老歌营销 KPI 管理与维护 ====================

    @Tool(description = "【老歌营销·曲目级·管理视图查KPI列表】查询老歌营销某年度的 KPI 管理列表（可管理/编辑视图）。"
            + "当用户想看可管理/编辑的老歌营销 KPI 列表时使用。"
            + "参数：year（年份，必填）、plat_id（平台ID-内部平台编号，必填，枚举见 platId 参数说明）、"
            + "track_name（可选）、dept_id（可选）。返回：集合列表（非分页）")
    public String queryOldTrackMktKpiMgt(
            @ToolParam(description = "数据年份，如 2026") Integer year,
            @ToolParam(description = "平台ID（必填）。" + BaseTdcTools.PLAT_INTERNAL_ENUM
                    + " 本模块仅识别 43=TME腾讯音乐, 3=网易云音乐, 1=QQ音乐, 8=酷我音乐, 9=酷狗音乐, 42=汽水音乐，传其他值（如86/112）将被忽略并返回全部平台数据") Integer platId,
            @ToolParam(description = "歌曲名关键词，模糊匹配（忽略大小写），可选", required = false) String trackName,
            @ToolParam(description = "部门ID（可选值见 queryTrackMktKpiDept 部门下拉列表），可选", required = false) Integer deptId) {
        Map<String, String> params = params();
        params.put("year", String.valueOf(year));
        params.put("plat_id", String.valueOf(platId));
        putIfNotNull(params, "track_name", trackName);
        putIfNotNull(params, "dept_id", deptId);
        return executeGet("queryOldTrackMktKpiMgt", "/backend/track-mkt-kpi/old/query-mgt", params);
    }

    @Tool(description = "【老歌营销·单曲目·按asset_id查单条KPI记录】按 asset_id 查询老歌营销 KPI 单条记录。"
            + "参数：asset_id（歌曲资产ID，必填）、year（年份，必填）。返回：单条记录")
    public String getOldTrackMktKpiByAssetId(
            @ToolParam(description = "歌曲资产ID（字符串，非数字），asset_id（必填）") String assetId,
            @ToolParam(description = "数据年份，如 2026") Integer year) {
        Map<String, String> params = params();
        params.put("asset_id", assetId);
        params.put("year", String.valueOf(year));
        return executeGet("getOldTrackMktKpiByAssetId",
                "/backend/track-mkt-kpi/old/get-by-asset-id", params);
    }

    @Tool(description = "【老歌营销·单曲目·按asset_id查基础信息】按 asset_id 查询老歌营销基础信息（不含 KPI）。"
            + "参数：asset_id（歌曲资产ID，必填）。返回：单条记录")
    public String getOldTrackMktByAssetId(
            @ToolParam(description = "歌曲资产ID（字符串，非数字），asset_id（必填）") String assetId) {
        Map<String, String> params = params();
        params.put("asset_id", assetId);
        return executeGet("getOldTrackMktByAssetId",
                "/backend/track-mkt-kpi/old/get-track-mkt-by-asset-id", params);
    }

    @Tool(description = "【老歌营销·写入·新增KPI记录】新增老歌营销 KPI 记录（POST /old）。"
            + "当用户想为某首歌添加老歌营销 KPI 时使用（填 promo_cost 需 mkt_kpi:promo_cost:add 权限）。"
            + "参数：asset_id（歌曲资产ID，字符串，必填）、plat_track_arr（平台-曲目数组，必填，元素结构 {plat_id:number, third_id_arr:string[]}，plat_id 为" + BaseTdcTools.PLAT_INTERNAL_ENUM
                    + " 本模块仅识别 43/3/1/8/9/42）、"
            + "mkt_date（营销日期，必填，格式 yyyy-MM-dd）、year（年份，如2026，必填）、promo_cost（推广费用，可选，需权限）")
    public String addOldTrackMktKpi(
            @ToolParam(description = "歌曲资产ID（字符串，非数字），asset_id（必填）") String assetId,
            @ToolParam(description = "平台-曲目数组，plat_track_arr（必填），每个元素结构为 {plat_id:number, third_id_arr:string[]}") Object platTrackArr,
            @ToolParam(description = "营销日期，mkt_date（必填），格式 yyyy-MM-dd") String mktDate,
            @ToolParam(description = "数据年份，如 2026") Integer year,
            @ToolParam(description = "推广费用，promo_cost，可选（需权限）", required = false) java.math.BigDecimal promoCost) {
        Map<String, Object> body = new HashMap<>();
        body.put("asset_id", assetId);
        body.put("plat_track_arr", platTrackArr);
        body.put("mkt_date", mktDate);
        body.put("year", year);
        if (promoCost != null) {
            body.put("promo_cost", promoCost);
        }
        return executePost("addOldTrackMktKpi", "/backend/track-mkt-kpi/old", body);
    }

    @Tool(description = "【老歌营销·写入·按asset_id编辑KPI记录】按 asset_id 编辑老歌营销 KPI 记录（PUT /old/edit-by-asset-id）。"
            + "当用户想修改某首歌的平台曲目、营销日期、推广费用时使用（修改 promo_cost 需 mkt_kpi:promo_cost:edit 权限）。"
            + "参数：asset_id（歌曲资产ID，字符串，必填）、plat_track_arr（必填，元素结构 {plat_id:number, third_id_arr:string[]}，plat_id 为" + BaseTdcTools.PLAT_INTERNAL_ENUM
                    + " 本模块仅识别 43/3/1/8/9/42）、"
            + "mkt_date_arr（营销日期数组，必填，元素格式 yyyy-MM-dd）、year（年份，必填）、promo_cost（推广费用，可选，需权限）")
    public String editOldTrackMktKpiByAssetId(
            @ToolParam(description = "歌曲资产ID（字符串，非数字），asset_id（必填）") String assetId,
            @ToolParam(description = "平台-曲目数组，plat_track_arr（必填），每个元素结构为 {plat_id:number, third_id_arr:string[]}", required = true) Object platTrackArr,
            @ToolParam(description = "营销日期数组，mkt_date_arr（必填），元素格式 yyyy-MM-dd", required = true) Object mktDateArr,
            @ToolParam(description = "数据年份，如 2026") Integer year,
            @ToolParam(description = "推广费用，promo_cost，可选（需权限）", required = false) java.math.BigDecimal promoCost) {
        Map<String, Object> body = new HashMap<>();
        body.put("asset_id", assetId);
        if (platTrackArr != null) {
            body.put("plat_track_arr", platTrackArr);
        }
        if (mktDateArr != null) {
            body.put("mkt_date_arr", mktDateArr);
        }
        body.put("year", year);
        if (promoCost != null) {
            body.put("promo_cost", promoCost);
        }
        return executePut("editOldTrackMktKpiByAssetId",
                "/backend/track-mkt-kpi/old/edit-by-asset-id", body);
    }

    @Tool(description = "【老歌营销·写入·按asset_id数组批量删除KPI记录】按 asset_id 数组批量删除老歌营销 KPI 记录。"
            + "参数：asset_id_arr（歌曲资产ID数组，必填）")
    public String removeOldTrackMktKpiByAssetIdArr(
            @ToolParam(description = "歌曲资产ID数组，asset_id_arr（必填）") Object assetIdArr) {
        Map<String, Object> body = new HashMap<>();
        body.put("asset_id_arr", assetIdArr);
        return executeDelete("removeOldTrackMktKpiByAssetIdArr",
                "/backend/track-mkt-kpi/old/remove-by-asset-id-arr", body);
    }

    // ==================== 老歌营销账号明细 ====================

    @Tool(description = "【老歌营销·单曲目·查账号明细数据】查询老歌营销歌曲的账号明细数据。"
            + "参数：asset_id（歌曲资产ID，必填）。返回：集合列表（非分页）")
    public String queryOldTrackMktAcctDetail(
            @ToolParam(description = "歌曲资产ID（字符串，非数字），asset_id（必填）") String assetId) {
        Map<String, String> params = params();
        params.put("asset_id", assetId);
        return executeGet("queryOldTrackMktAcctDetail",
                "/backend/track-mkt-kpi/old/query-acct-detail", params);
    }

    @Tool(description = "【老歌营销·写入·删除账号明细数据】删除老歌营销歌曲的账号明细数据。"
            + "参数：asset_id（歌曲资产ID，必填）")
    public String removeOldTrackMktAcctDetail(
            @ToolParam(description = "歌曲资产ID（字符串，非数字），asset_id（必填）") String assetId) {
        Map<String, Object> body = new HashMap<>();
        body.put("asset_id", assetId);
        return executeDelete("removeOldTrackMktAcctDetail",
                "/backend/track-mkt-kpi/old/remove-acct-detail", body);
    }

    // ==================== 通用查询 ====================

    @Tool(description = "【通用·单曲目·按asset_id+平台查第三方歌曲列表】查询某首歌在某平台匹配的第三方歌曲列表（含 third_id 等映射信息）。"
            + "当用户想查看某首歌在某平台的第三方匹配信息时使用。"
            + "参数：asset_id（歌曲资产ID，必填）、plat_id（平台ID-内部平台编号，必填，枚举见 platId 参数说明）。返回：集合列表（非分页）")
    public String queryThirdTrackByAssetIdAndPlatId(
            @ToolParam(description = "歌曲资产ID（字符串，非数字），asset_id（必填）") String assetId,
            @ToolParam(description = "平台ID（必填）。" + BaseTdcTools.PLAT_INTERNAL_ENUM
                    + " 本模块仅识别 43=TME腾讯音乐, 3=网易云音乐, 1=QQ音乐, 8=酷我音乐, 9=酷狗音乐, 42=汽水音乐，传其他值（如86/112）将被忽略并返回全部平台数据") Integer platId) {
        Map<String, String> params = params();
        params.put("asset_id", assetId);
        params.put("plat_id", String.valueOf(platId));
        return executeGet("queryThirdTrackByAssetIdAndPlatId",
                "/backend/track-mkt-kpi/query-third-track-by-asset-id-and-plat-id", params);
    }

    @Tool(description = "查询歌曲营销 KPI 模块的部门列表（下拉选项）。"
            + "当用户想获取部门筛选下拉项时使用。无参数。")
    public String queryTrackMktKpiDept() {
        return executeGet("queryTrackMktKpiDept", "/backend/track-mkt-kpi/query-dept", null);
    }
}
