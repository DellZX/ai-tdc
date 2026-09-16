package com.aitdc.mcp.tool;

import java.util.HashMap;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.client.TdcApiClient;
import com.aitdc.service.mcp.McpToolLogService;

/**
 * 秀动演出工具集：对应 center-data 后端演出相关接口。
 * 涵盖：演出活动 BI 数据、演出销售数据、演出运营数据、秀动发行核心歌曲数据。
 *
 * <p>对应 center-data 后端：
 * <ul>
 *   <li>/center-data/backend/showstart-bi-activity/*</li>
 *   <li>/center-data/backend/showstart-sale/*</li>
 *   <li>/center-data/backend/showstart-operation/*</li>
 *   <li>/center-data/backend/lab/ssp-data/*</li>
 * </ul>
 *
 * <p>说明：Excel 导出与文件上传接口返回二进制流或需 MultipartFile 参数，
 * 不适合作为 MCP @Tool 方法（返回 String），故未包含。
 *
 * @author ai-tdc
 * @date 2026-08-04
 */
@Component
public class ShowstartTools extends BaseTdcTools {

    public ShowstartTools(TdcApiClient tdcApiClient, McpToolLogService mcpToolLogService) {
        super(tdcApiClient, mcpToolLogService);
    }

    // ==================== 演出活动 BI 数据 ====================

    @Tool(description = "查询演出活动 BI 数据列表，支持分页及多维度筛选。"
            + "当用户想查看演出活动数据（含演出类型、活动、艺人、场地、城市等筛选）时使用。"
            + "参数：page_num（页码，默认1）、page_size（每页条数，默认40）、"
            + "start_date（起始日期，yyyy-MM-dd，可选）、end_date（结束日期，yyyy-MM-dd，可选）、"
            + "show_types（演出类型，逗号分隔，如 1,2，可选）、activity_id（活动ID，可选）、"
            + "activity_title（活动名称，可选）、artist_ids（艺人ID，逗号分隔，可选）、"
            + "site_ids（场地ID，逗号分隔，可选）、city_codes（城市编码，逗号分隔，可选）、"
            + "time_type（时间类型：startTime=开演时间/createTime=发起时间，可选）、"
            + "status（状态，逗号分隔：0未提交/1等待审核/2预售中/3活动结束/4活动取消/5审核未通过，可选）")
    public String getShowstartActivityData(
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认40", required = false) Integer pageSize,
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd，可选", required = false) String endDate,
            @ToolParam(description = "演出类型，逗号分隔，如 1,2，可选", required = false) String showTypes,
            @ToolParam(description = "活动ID，可选", required = false) Integer activityId,
            @ToolParam(description = "活动名称，可选", required = false) String activityTitle,
            @ToolParam(description = "艺人ID，逗号分隔，可选", required = false) String artistIds,
            @ToolParam(description = "场地ID，逗号分隔，可选", required = false) String siteIds,
            @ToolParam(description = "城市编码，逗号分隔，可选", required = false) String cityCodes,
            @ToolParam(description = "时间类型：startTime=开演时间/createTime=发起时间，可选", required = false) String timeType,
            @ToolParam(description = "状态，逗号分隔：0未提交/1等待审核/2预售中/3活动结束/4活动取消/5审核未通过，可选", required = false) String status) {
        Map<String, String> params = params();
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 40);
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        putIfNotNull(params, "show_types", showTypes);
        putIfNotNull(params, "activity_id", activityId);
        putIfNotNull(params, "activity_title", activityTitle);
        putIfNotNull(params, "artist_ids", artistIds);
        putIfNotNull(params, "site_ids", siteIds);
        putIfNotNull(params, "city_codes", cityCodes);
        putIfNotNull(params, "time_type", timeType);
        putIfNotNull(params, "status", status);
        return executeGet("getShowstartActivityData", "/backend/showstart-bi-activity/show-activity-data", params);
    }

    @Tool(description = "按名称模糊查询艺人列表。"
            + "当用户需要搜索艺人（如筛选演出活动时选择艺人）时使用。"
            + "参数：name（艺人名称关键词，可选）")
    public String getArtistByFuzzyName(
            @ToolParam(description = "艺人名称关键词，可选", required = false) String name) {
        Map<String, String> params = params();
        putIfNotNull(params, "name", name);
        return executeGet("getArtistByFuzzyName", "/backend/showstart-bi-activity/artist-fuzzy-name", params);
    }

    @Tool(description = "按名称模糊查询演出场地列表。"
            + "当用户需要搜索场地（如筛选演出活动时选择场地）时使用。"
            + "参数：site_name（场地名称关键词，可选）")
    public String getSitesByFuzzyName(
            @ToolParam(description = "场地名称关键词，可选", required = false) String siteName) {
        Map<String, String> params = params();
        putIfNotNull(params, "site_name", siteName);
        return executeGet("getSitesByFuzzyName", "/backend/showstart-bi-activity/site-fuzzy-name", params);
    }

    @Tool(description = "获取城市树形结构数据（省-市层级）。"
            + "当用户需要获取地区筛选项或展示城市层级时使用。无参数。")
    public String getCityTree() {
        return executeGet("getCityTree", "/backend/showstart-bi-activity/city-tree", null);
    }

    // ==================== 演出销售数据 ====================

    @Tool(description = "查询演出销售汇总数据，包括总销售额、票数等概览指标。"
            + "当用户想查看演出销售的总体概况时使用。"
            + "参数：start_date（起始日期，yyyy-MM-dd，可选）、end_date（结束日期，yyyy-MM-dd，可选）、"
            + "show_types（演出类型，逗号分隔，可选）、activity_managers（活动负责人ID，逗号分隔，可选）、"
            + "order_behave_type（下单行为类型，逗号分隔，可选，取值：0全部/1普通订单/2候补订单/4定时购订单）")
    public String getShowSaleSummary(
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd，可选", required = false) String endDate,
            @ToolParam(description = "演出类型，逗号分隔，可选", required = false) String showTypes,
            @ToolParam(description = "活动负责人ID，逗号分隔，可选", required = false) String activityManagers,
            @ToolParam(description = "下单行为类型，逗号分隔：0全部/1普通订单/2候补订单/4定时购订单，可选", required = false) String orderBehaveType) {
        Map<String, String> params = params();
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        putIfNotNull(params, "show_types", showTypes);
        putIfNotNull(params, "activity_managers", activityManagers);
        putIfNotNull(params, "order_behave_type", orderBehaveType);
        return executeGet("getShowSaleSummary", "/backend/showstart-sale/show-sale-summary", params);
    }

    @Tool(description = "查询演出销售明细数据列表，支持分页、排序及多维度筛选。"
            + "当用户想查看每场演出的销售明细时使用。"
            + "参数：page_num（页码，默认1）、page_size（每页条数，默认40）、"
            + "start_date（起始日期，yyyy-MM-dd，可选）、end_date（结束日期，yyyy-MM-dd，可选）、"
            + "show_types（演出类型，逗号分隔，可选）、activity_managers（活动负责人ID，逗号分隔，可选）、"
            + "order_by（排序字段：activity_id演出ID/total_gmv_amount总GMV，可选）、sort（排序方向，取值 asc/desc，可选）、"
            + "order_behave_type（下单行为类型，逗号分隔：0全部/1普通订单/2候补订单/4定时购订单，可选）")
    public String queryShowSaleData(
            @ToolParam(description = "页码，默认1", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，默认40", required = false) Integer pageSize,
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd，可选", required = false) String endDate,
            @ToolParam(description = "演出类型，逗号分隔，可选", required = false) String showTypes,
            @ToolParam(description = "活动负责人ID，逗号分隔，可选", required = false) String activityManagers,
            @ToolParam(description = "排序字段：activity_id演出ID/total_gmv_amount总GMV，可选", required = false) String orderBy,
            @ToolParam(description = "排序方向，取值 asc/desc，可选", required = false) String sort,
            @ToolParam(description = "下单行为类型，逗号分隔：0全部/1普通订单/2候补订单/4定时购订单，可选", required = false) String orderBehaveType) {
        Map<String, String> params = params();
        putIfNotNull(params, "page_num", pageNum != null ? pageNum : 1);
        putIfNotNull(params, "page_size", pageSize != null ? pageSize : 40);
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        putIfNotNull(params, "show_types", showTypes);
        putIfNotNull(params, "activity_managers", activityManagers);
        putIfNotNull(params, "order_by", orderBy);
        putIfNotNull(params, "sort", sort);
        putIfNotNull(params, "order_behave_type", orderBehaveType);
        return executeGet("queryShowSaleData", "/backend/showstart-sale/show-sale-data", params);
    }

    @Tool(description = "获取演出活动类型树形结构。"
            + "当用户需要获取活动类型分类树（用于筛选项）时使用。"
            + "参数：parent_id（父节点ID，默认33）")
    public String getActivityTypeTree(
            @ToolParam(description = "父节点ID，默认33", required = false) Integer parentId) {
        Map<String, String> params = params();
        putIfNotNull(params, "parentId", parentId != null ? parentId : 33);
        return executeGet("getActivityTypeTree", "/backend/showstart-sale/activity-type-tree", params);
    }

    @Tool(description = "获取秀动系统所有管理员用户列表。"
            + "当用户需要获取活动负责人选项列表时使用。无参数。")
    public String getShowstartAllAdminUser() {
        return executeGet("getShowstartAllAdminUser", "/backend/showstart-sale/admin-user-all", null);
    }

    // ==================== 演出运营数据 ====================

    @Tool(description = "查询演出运营汇总数据，包括总场次、总票房等概览指标。"
            + "当用户想查看演出运营的总体概况时使用。"
            + "参数：start_date（起始日期，yyyy-MM-dd，可选）、end_date（结束日期，yyyy-MM-dd，可选）")
    public String getShowOperationSummary(
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd，可选", required = false) String endDate) {
        Map<String, String> params = params();
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        return executeGet("getShowOperationSummary", "/backend/showstart-operation/summary-data", params);
    }

    @Tool(description = "查询演出运营折线图数据，按日期返回趋势指标。"
            + "当用户想查看演出运营指标随时间的变化趋势时使用。"
            + "参数：start_date（起始日期，yyyy-MM-dd，可选）、end_date（结束日期，yyyy-MM-dd，可选）、"
            + "type（数据类型，必填，取值：addUser新增用户/activeUser活跃用户/coreUser核心用户/validOrder有效订单/orderConvertRate下单转化率）")
    public String getShowOperationLineData(
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd，可选", required = false) String endDate,
            @ToolParam(description = "数据类型，必填，取值：addUser新增用户/activeUser活跃用户/coreUser核心用户/validOrder有效订单/orderConvertRate下单转化率") String type) {
        Map<String, String> params = params();
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        params.put("type", type);
        return executeGet("getShowOperationLineData", "/backend/showstart-operation/line-data", params);
    }

    // ==================== 秀动发行-核心歌曲数据 ====================

    @Tool(description = "查询秀动发行核心歌曲数据列表，支持分页、排序及多维度筛选。"
            + "当用户想查看核心歌曲的播放、合同、专辑、商务等维度的数据时使用。"
            + "参数：pag_num（页码，可选，注意后端字段即 pag_num）、page_size（每页条数，可选）、"
            + "start_date（起始日期，yyyy-MM-dd，可选）、end_date（结束日期，yyyy-MM-dd，可选）、"
            + "data_source（数据来源，可选，取值：0全部/86 TME/112网易云）、business_director（商务负责人ID，可选）、"
            + "sort_fields（排序字段，逗号分隔，可选）、sort_orders（排序方向，逗号分隔，取值 asc/desc，可选）、"
            + "tab_type（标签类型，song=歌曲/album专辑/contract合同/business商务，可选）")
    public String getCoreTrackData(
            @ToolParam(description = "页码，可选，后端字段即 pag_num", required = false) Integer pageNum,
            @ToolParam(description = "每页条数，可选", required = false) Integer pageSize,
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd，可选", required = false) String endDate,
            @ToolParam(description = "数据来源，可选，取值：0全部/86 TME/112网易云", required = false) Integer dataSource,
            @ToolParam(description = "商务负责人ID，可选", required = false) Integer businessDirector,
            @ToolParam(description = "排序字段，逗号分隔，可选", required = false) String sortFields,
            @ToolParam(description = "排序方向，逗号分隔，取值 asc/desc，可选", required = false) String sortOrders,
            @ToolParam(description = "标签类型，song=歌曲/album专辑/contract合同/business商务，可选", required = false) String tabType) {
        Map<String, String> params = params();
        putIfNotNull(params, "pag_num", pageNum);
        putIfNotNull(params, "page_size", pageSize);
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        putIfNotNull(params, "data_source", dataSource);
        putIfNotNull(params, "business_director", businessDirector);
        putIfNotNull(params, "sort_fields", sortFields);
        putIfNotNull(params, "sort_orders", sortOrders);
        putIfNotNull(params, "tab_type", tabType);
        return executeGet("getCoreTrackData", "/backend/lab/ssp-data/core-track-data", params);
    }

    @Tool(description = "按合同编号查询合同详情及关联的核心歌曲数据。"
            + "当用户想根据合同编号查看合同下的歌曲明细时使用。"
            + "参数：cont_code（合同编号，必填）")
    public String getContractDetailByContCode(
            @ToolParam(description = "合同编号") String contCode) {
        Map<String, String> params = params();
        params.put("cont_code", contCode);
        return executeGet("getContractDetailByContCode", "/backend/lab/ssp-data/to-manage/contract-detail-code", params);
    }

    @Tool(description = "新增合同与歌曲的关联关系。"
            + "当用户需要在核心歌曲管理中为歌曲绑定合同时使用。"
            + "参数：cert_no（证书编号，必填）、cont_cost（合同金额，可选）、"
            + "cont_song_cnt（合同歌曲数，可选）、cp_remark（CP备注，可选）、"
            + "business_director（商务负责人ID，可选）")
    public String addContractRelation(
            @ToolParam(description = "证书编号") String certNo,
            @ToolParam(description = "合同金额，可选", required = false) String contCost,
            @ToolParam(description = "合同歌曲数，可选", required = false) Integer contSongCnt,
            @ToolParam(description = "CP备注，可选", required = false) String cpRemark,
            @ToolParam(description = "商务负责人ID，可选", required = false) Integer businessDirector) {
        Map<String, Object> body = new HashMap<>();
        body.put("cert_no", certNo);
        if (contCost != null) {
            body.put("cont_cost", contCost);
        }
        if (contSongCnt != null) {
            body.put("cont_song_cnt", contSongCnt);
        }
        if (cpRemark != null) {
            body.put("cp_remark", cpRemark);
        }
        if (businessDirector != null) {
            body.put("business_director", businessDirector);
        }
        return executePost("addContractRelation", "/backend/lab/ssp-data/to-manage/add-contract-relation", body);
    }

    @Tool(description = "删除合同与歌曲的关联关系。"
            + "当用户需要在核心歌曲管理中解除歌曲与合同的绑定时使用。"
            + "参数：cert_no（证书编号，必填）、business_director（商务负责人ID，可选）、"
            + "cont_cost（合同金额，可选）、cont_song_cnt（合同歌曲数，可选）、cp_remark（CP备注，可选）")
    public String deleteContract(
            @ToolParam(description = "证书编号") String certNo,
            @ToolParam(description = "商务负责人ID，可选", required = false) Integer businessDirector,
            @ToolParam(description = "合同金额，可选", required = false) String contCost,
            @ToolParam(description = "合同歌曲数，可选", required = false) Integer contSongCnt,
            @ToolParam(description = "CP备注，可选", required = false) String cpRemark) {
        Map<String, Object> body = new HashMap<>();
        body.put("cert_no", certNo);
        if (businessDirector != null) {
            body.put("business_director", businessDirector);
        }
        if (contCost != null) {
            body.put("cont_cost", contCost);
        }
        if (contSongCnt != null) {
            body.put("cont_song_cnt", contSongCnt);
        }
        if (cpRemark != null) {
            body.put("cp_remark", cpRemark);
        }
        return executeDelete("deleteContract", "/backend/lab/ssp-data/to-manage/delete-contract", body);
    }

    @Tool(description = "查询所有有合同关联的用户列表。"
            + "当用户需要获取合同关联的用户选项列表时使用。无参数。")
    public String getAllUserByContract() {
        return executeGet("getAllUserByContract", "/backend/lab/ssp-data/all-user", null);
    }

    @Tool(description = "查询核心歌曲的每日播放详情数据。"
            + "当用户想查看某首歌曲/专辑/合同/商务在指定时间范围内的每日播放明细时使用。"
            + "参数：param（查询参数，如 tsid/upc/合同编号/商务负责人，必填）、"
            + "data_source（数据来源，必填，取值：0全部/86 TME/112网易云）、"
            + "start_date（起始日期，yyyy-MM-dd，必填）、end_date（结束日期，yyyy-MM-dd，必填）、"
            + "tab_type（标签类型，song=歌曲/album专辑/contract合同/business商务，可选）")
    public String getCoreTrackDetail(
            @ToolParam(description = "查询参数，如 tsid/upc/合同编号/商务负责人") String param,
            @ToolParam(description = "数据来源，取值：0全部/86 TME/112网易云") Integer dataSource,
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd") String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd") String endDate,
            @ToolParam(description = "标签类型，song=歌曲/album专辑/contract合同/business商务，可选", required = false) String tabType) {
        Map<String, String> params = params();
        params.put("param", param);
        params.put("data_source", String.valueOf(dataSource));
        params.put("start_date", startDate);
        params.put("end_date", endDate);
        putIfNotNull(params, "tab_type", tabType);
        return executeGet("getCoreTrackDetail", "/backend/lab/ssp-data/core-track-detail", params);
    }

    @Tool(description = "查询核心歌曲统计数据，包括总歌曲数、总播放量等概览指标。"
            + "当用户想查看核心歌曲的整体统计概况时使用。"
            + "参数：start_date（起始日期，yyyy-MM-dd，可选）、end_date（结束日期，yyyy-MM-dd，可选）")
    public String getCoreTrackStatistics(
            @ToolParam(description = "起始日期，格式 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd，可选", required = false) String endDate) {
        Map<String, String> params = params();
        putIfNotNull(params, "start_date", startDate);
        putIfNotNull(params, "end_date", endDate);
        return executeGet("getCoreTrackStatistics", "/backend/lab/ssp-data/core-track-statistics", params);
    }

    @Tool(description = "查询核心歌曲今日数据，包括今日播放量、新增歌曲数等当日指标。"
            + "当用户想查看核心歌曲的当日实时数据时使用。无参数。")
    public String getCoreTrackTodayData() {
        return executeGet("getCoreTrackTodayData", "/backend/lab/ssp-data/core-track-today-data", null);
    }
}
