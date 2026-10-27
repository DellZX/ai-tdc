package com.aitdc.mcp.tool;

import java.util.List;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.context.AuthContextHolder;
import com.aitdc.dto.DashboardListItem;
import com.aitdc.dto.DashboardWidgetSaveRequest;
import com.aitdc.model.DashboardWidget;
import com.aitdc.service.dashboard.DashboardService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * 看板管理工具：AI 连续对话修改已有看板的入口（区别于 DashboardWidgetTools 的提案确认制）。
 *
 * <p>职责边界：<b>修改/删除立即生效，无需用户确认</b>——用户明确说"改/删"时调用，
 * 结果直接返回最新状态；新增卡片仍必须走 proposeWidget 提案（前端确认落库）。
 * 修改会全字段覆盖，因此 AI 必须先 listDashboardWidgets 拿到当前定义再全量传参。</p>
 *
 * <p>所有写操作复用 {@link DashboardService} 的 owner 鉴权与保存校验
 * （修改 SQL 同样过 LIMIT 禁令/GROUP BY/守卫全套规则），失败抛可读异常供模型修正。</p>
 *
 * @author ai-tdc
 * @date 2026-10-26
 */
@Component
public class DashboardManageTools {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final DashboardService dashboardService;

    public DashboardManageTools(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @Tool(description = "列出我的看板：返回看板 id/名称/描述/卡片数量。"
            + "用户要求修改或删除已有看板内容前，先用本工具找到目标看板 id。")
    public String listMyDashboards() {
        Long userId = requireUserId();
        List<DashboardListItem> items = dashboardService.listMine(userId);
        ArrayNode array = OBJECT_MAPPER.createArrayNode();
        for (DashboardListItem item : items) {
            ObjectNode node = array.addObject();
            node.put("dashboard_id", item.id());
            node.put("name", item.name());
            node.put("description", item.description() == null ? "" : item.description());
            node.put("widget_count", item.widgetCount());
        }
        return array.toString();
    }

    @Tool(description = "查看看板卡片清单：返回每张卡片的 widget_id/标题/图表类型/SQL 数据定义全文。"
            + "修改卡片前必须先调用本工具获取当前定义，再全量传参调用 updateWidget。")
    public String listDashboardWidgets(
            @ToolParam(description = "目标看板 id（来自 listMyDashboards）") Long dashboardId) {
        Long userId = requireUserId();
        // getDashboard 内部做可访问鉴权（不存在/无权直接抛异常），widgets 键即卡片清单
        Object detail = dashboardService.getDashboard(userId, dashboardId);
        @SuppressWarnings("unchecked")
        List<DashboardWidget> widgets = (List<DashboardWidget>)
                ((Map<String, Object>) detail).get("widgets");
        ArrayNode array = OBJECT_MAPPER.createArrayNode();
        for (DashboardWidget widget : widgets) {
            ObjectNode node = array.addObject();
            node.put("widget_id", widget.getId());
            node.put("title", widget.getTitle());
            node.put("chart_type", widget.getChartType());
            node.put("data_source_type", widget.getDataSourceType());
            node.put("data_definition", widget.getDataDefinition());
            node.put("filter_schema", widget.getFilterSchema());
            node.put("default_order_by", widget.getDefaultOrderBy());
        }
        return array.toString();
    }

    @Tool(description = "修改看板卡片（立即生效，无需用户确认）：全字段覆盖更新，"
            + "必须先 listDashboardWidgets 获取当前定义并把未变更字段原样传入。"
            + "修改 SQL 同样执行安全校验（禁止 LIMIT、line/bar 必须 GROUP BY、表格必须 defaultOrderBy、"
            + "列名须先经 describeTable 核实）。失败会返回具体原因，修正后重试。"
            + "新增卡片禁止用本工具，走 proposeWidget 提案。")
    public String updateWidget(
            @ToolParam(description = "目标卡片 id（来自 listDashboardWidgets）") Long widgetId,
            @ToolParam(description = "卡片标题") String title,
            @ToolParam(description = "图表类型，只支持 kpi/line/bar/table") String chartType,
            @ToolParam(description = "SQL 数据定义：参数化只读 SELECT，禁止自带 LIMIT；"
                    + "未变更时必须原样传入当前定义") String dataDefinition,
            @ToolParam(description = "参数声明 JSON 数组，每项 {name,type,label}；无参数传 []；"
                    + "未变更时必须原样传入") String filterSchema,
            @ToolParam(description = "默认排序（如 'play_count DESC'）；table 类型必填，其余传空串；"
                    + "未变更时必须原样传入") String defaultOrderBy,
            @ToolParam(required = false, description = "可选，ECharts 附加配置 JSON；未变更时必须原样传入")
            String chartOptions) {
        Long userId = requireUserId();
        DashboardWidgetSaveRequest request = new DashboardWidgetSaveRequest(
            title, "SQL", dataDefinition, chartType,
            chartOptions == null ? "" : chartOptions,
            filterSchema == null ? "[]" : filterSchema,
            defaultOrderBy == null ? "" : defaultOrderBy,
            null, 0, null);
        DashboardWidget updated = dashboardService.updateWidget(userId, widgetId, request);
        ObjectNode result = OBJECT_MAPPER.createObjectNode();
        result.put("ok", true);
        result.put("widget_id", updated.getId());
        result.put("dashboard_id", updated.getDashboardId());
        result.put("title", updated.getTitle());
        result.put("message", "卡片已修改并立即生效");
        return result.toString();
    }

    @Tool(description = "请求删除看板卡片（不会直接删除，需用户在前端确认后才真正生效）："
            + "返回删除确认信息，前端渲染确认卡，用户点击确认后执行删除。"
            + "仅当用户明确要求删除卡片时调用。")
    public String deleteWidget(
            @ToolParam(description = "目标卡片 id（来自 listDashboardWidgets）") Long widgetId) {
        Long userId = requireUserId();
        // 校验 owner 并取卡片归属信息（标题/看板名），供前端确认卡展示
        Map<String, Object> widget = dashboardService.findOwnedWidgetDetail(userId, widgetId);
        // 删除提案 JSON：与 proposeWidget 同链路（全量下发 + 落库），前端按 type 识别渲染确认卡
        ObjectNode proposal = OBJECT_MAPPER.createObjectNode();
        proposal.put("type", "widget_delete_proposal");
        proposal.put("widget_id", ((Number) widget.get("widget_id")).longValue());
        proposal.put("title", String.valueOf(widget.get("title")));
        proposal.put("dashboard_id", ((Number) widget.get("dashboard_id")).longValue());
        proposal.put("dashboard_name", String.valueOf(widget.get("dashboard_name")));
        return proposal.toString();
    }

    /** 当前登录用户 id（兜底校验登录态） */
    private Long requireUserId() {
        Integer userId = AuthContextHolder.getUserId();
        if (userId == null) {
            throw new IllegalStateException("未登录或登录态失效，请重新登录");
        }
        return userId.longValue();
    }
}
