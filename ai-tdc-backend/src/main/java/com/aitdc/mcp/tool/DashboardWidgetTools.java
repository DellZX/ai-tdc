package com.aitdc.mcp.tool;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.context.AuthContextHolder;
import com.aitdc.dto.DashboardWidgetSaveRequest;
import com.aitdc.service.dashboard.DashboardService;
import com.aitdc.service.dashboard.DashboardWidgetDataService;
import com.aitdc.util.SqlIdentifierFixer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * 看板卡片提案工具：AI 搭看板的出口，校验通过后产出结构化提案 JSON。
 *
 * <p>职责边界：本工具<b>只校验 + 出提案，不落库</b>。返回的 JSON 带固定
 * type=widget_proposal 标记，前端识别后渲染预览卡片（真实取数一次），
 * 用户选择目标看板确认后才走 POST /ai-tdc/dashboard/{id}/widget 保存
 * ——与附件下载链接的"工具结果 → 前端特殊渲染"交互模式同构。</p>
 *
 * <p>校验复用 {@link DashboardService#validateWidget} 全套规则：
 * SQL 禁自带 LIMIT、line-bar 必须 GROUP BY、table 必须默认排序、
 * guardSql 全套守卫（表可见性按当前用户=提案人=未来 owner 实时校验）。
 * 校验失败抛异常，错误消息面向模型可读，可修正后重新提案。</p>
 *
 * <p>降错三层防线（把 ClickHouse 执行期错误闭环在 AI 对话环内，业务无感）：
 * ① 入口 {@link SqlIdentifierFixer} 自动补反引号修复裸中文标识符；
 * ② 校验后预执行自检一次（default 参数注入 + LIMIT 20），语法/列名/权限类
 * 错误抛给 AI 自修，坏 SQL 不流入前端预览；③ 执行层（DbQueryTools）对存量
 * 坏 SQL 的中文语法错误兜底自愈重试。</p>
 *
 * @author ai-tdc
 * @date 2026-10-26
 */
@Component
public class DashboardWidgetTools {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final DashboardService dashboardService;

    private final DashboardWidgetDataService widgetDataService;

    public DashboardWidgetTools(DashboardService dashboardService, DashboardWidgetDataService widgetDataService) {
        this.dashboardService = dashboardService;
        this.widgetDataService = widgetDataService;
    }

    @Tool(description = "看板卡片提案：把数据分析结果固化为可重复执行的看板卡片（SQL 数据定义）。"
            + "用户想把数据做成看板/卡片/图表时调用本工具提交提案，前端会渲染预览卡片供用户确认。"
            + "搭建整块看板（多张卡片）时，同一看板的所有提案必须传相同的 dashboardName"
            + "（取用户消息里指定的看板名，未指定则按业务起名），前端会打包成一次确认。"
            + "硬性规范："
            + "① dataDefinition 是一条参数化只读 SELECT（ClickHouse 方言），禁止自带 LIMIT"
            + "（分页限行由看板执行层统一包装）；"
            + "② line/bar 卡片必须含 GROUP BY 聚合（图表需要多个数据点）；kpi 卡片用 SUM/COUNT 等聚合返回单值或少量值；"
            + "③ table 卡片必须提供 defaultOrderBy 保证翻页稳定；defaultOrderBy 必须引用"
            + "最外层 SELECT 的输出别名（SQL 里 rn AS `排名` 则写 `排名` ASC），"
            + "禁止用内层 CTE 别名/原始列名（如 rn、play_cnt）——执行层在子查询外排序，只能看到输出列名；"
            + "④ 可调参数用 {param_name} 占位符写进 SQL，并在 filterSchema 中声明"
            + "（JSON 数组，每项 {name,type,label,default}，type 取 date/number/string，date 格式 yyyy-MM-dd），"
            + "SQL 的 WHERE 里引用占位符如 {date_start}；无参数则 filterSchema 传空数组；"
            + "⑤ SQL 引用的表必须先经 searchTables 确认在当前用户授权范围内，"
            + "列名必须先经 describeTable 核实真实存在，禁止凭表名猜测列名；"
            + "⑥ 数值列必须用中文别名，KPI 指标块与图表图例直接显示列名，"
            + "英文列名会让看板满屏英文；"
            + "中文别名/中文列名必须用反引号包裹——ClickHouse 不支持裸中文标识符，裸写必报语法错误："
            + "正确写法 sum(play_count) AS `播放量`，错误写法 AS 播放量；"
            + "⑦ filterSchema 每个参数必须带 default 默认值，且默认值必须真实命中数据："
            + "date 型先 queryDb 查该维度实际存在的最近周期（周表查 max(周期列)），禁止凭当前日期推算；"
            + "number 型（如年份）给数据中实际存在的最新值。无默认值会导致卡片首屏无数据。"
            + "⑧ chartOptions 可选，放 ECharts 附加配置 JSON（如轴名/单位 {\"yAxisName\":\"播放量\"}）。"
            + "校验失败会返回具体原因，修正后重新提案。参数："
            + "title（卡片标题）、chartType（kpi/line/bar/table）、dataDefinition（参数化 SELECT）、"
            + "filterSchema（参数声明 JSON 数组或空数组）、defaultOrderBy（表格必填）、chartOptions（可选）、"
            + "dashboardName（整组看板名，可选）。")
    public String proposeWidget(
            @ToolParam(description = "卡片标题，简洁业务化，如「近7日各平台播放量趋势」") String title,
            @ToolParam(description = "图表类型，只支持四种：kpi（数字卡）/ line（折线）/ bar（柱状）/ table（表格）；"
                    + "禁止 pie/饼图、地图等其他类型") String chartType,
            @ToolParam(description = "SQL 数据定义：参数化只读 SELECT，禁止自带 LIMIT，"
                    + "可调参数用 {param_name} 占位；中文别名/列名必须反引号包裹（如 AS `播放量`），裸中文必报语法错误；"
                    + "line 类型请按时间/维度列升序输出"
                    + "（ORDER BY ... ASC），保证图表 x 轴从左到右呈现趋势") String dataDefinition,
            @ToolParam(description = "参数声明 JSON 数组，每项 {name,type,label}，type 取 date/number/string；"
                    + "无参数传 []") String filterSchema,
            @ToolParam(description = "默认排序，如 'play_count DESC, id ASC'；table 类型必填，其余类型可传空串")
            String defaultOrderBy,
            @ToolParam(description = "可选，ECharts 附加配置 JSON（轴名/单位等），如 {\"yAxisName\":\"播放量\"}；"
                    + "不需要传空串") String chartOptions,
            @ToolParam(required = false, description = "可选，整组提案的目标看板名；同一看板的多张卡片传相同值，"
                    + "前端会打包为一次「创建看板并保存全部」确认") String dashboardName) {

        // 1. 裸中文标识符无感修复：AI 偶发漏写反引号时自动补齐（ClickHouse 不支持裸中文标识符），
        //    修复后的 SQL 用于校验、预执行与提案落库，业务与 AI 均无感知
        String fixedSql = SqlIdentifierFixer.quoteChineseIdentifiers(dataDefinition);

        // 2. 组装标准保存 DTO 复用同一套校验（当前用户=提案人=未来 owner）
        DashboardWidgetSaveRequest request = new DashboardWidgetSaveRequest(
            title, "SQL", fixedSql, chartType,
            chartOptions == null ? "" : chartOptions,
            filterSchema == null ? "[]" : filterSchema,
            defaultOrderBy == null ? "" : defaultOrderBy,
            null, 0, null);
        Integer userId = AuthContextHolder.getUserId();
        dashboardService.validateWidget(request, userId == null ? null : userId.longValue());

        // 3. 预执行自检：真实执行一次（default 参数注入 + LIMIT 20），执行期错误
        //    （语法/列名/权限/参数格式）在此处抛出并由 AI 读取自修，不流入前端预览
        widgetDataService.precheckWidgetSql(userId == null ? null : userId.longValue(), request);

        // 校验通过：产出提案 JSON（前端按 type=widget_proposal 识别渲染预览；
        // proposal_id 随前端确认保存回传落库，历史回放时据此回查"已保存"状态）
        String proposalId = java.util.UUID.randomUUID().toString();
        ObjectNode proposal = OBJECT_MAPPER.createObjectNode();
        proposal.put("type", "widget_proposal");
        proposal.put("proposal_id", proposalId);
        proposal.put("title", title);
        proposal.put("chart_type", chartType);
        proposal.put("data_source_type", "SQL");
        proposal.put("data_definition", fixedSql.trim());
        proposal.put("filter_schema", filterSchema == null ? "[]" : filterSchema);
        proposal.put("default_order_by", defaultOrderBy == null ? "" : defaultOrderBy);
        proposal.put("chart_options", chartOptions == null ? "" : chartOptions);
        // 整组看板名（可选）：同看板多张提案传相同值，前端打包成一次确认
        if (dashboardName != null && !dashboardName.isBlank()) {
            proposal.put("dashboard_name", dashboardName.trim());
        }
        proposal.put("message", "卡片提案已生成，请在前端预览确认后选择目标看板保存");
        return proposal.toString();
    }
}
