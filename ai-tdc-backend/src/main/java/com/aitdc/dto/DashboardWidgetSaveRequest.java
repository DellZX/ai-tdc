package com.aitdc.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 保存/更新看板卡片请求 DTO。
 *
 * <p>dataDefinition 只能源自 AI 提案（propose_widget）链路，用户不可手改；
 * 后端保存时执行全套安全校验（SQL 守卫/图表聚合/排序规范，见 DashboardService）。</p>
 *
 * @param title           卡片标题
 * @param dataSourceType  数据源类型：SQL / API
 * @param dataDefinition  SQL 型：参数化 SELECT；API 型：{path, method, params} JSON
 * @param chartType       图表类型：kpi / line / bar / table
 * @param chartOptions    ECharts 追加配置 JSON（可选）
 * @param filterSchema    可调参数声明 JSON（可选）
 * @param defaultOrderBy  默认排序（SQL 型表格卡片必填）
 * @param positionJson    网格位置 JSON（可选）
 * @param refreshInterval 刷新间隔秒（0=手动）
 * @param proposalId      AI 提案 id（proposeWidget 产出，前端确认保存时回传，用于保存状态回查；可选）
 */
public record DashboardWidgetSaveRequest(
        @NotBlank(message = "title不能为空")
        @Size(max = 100, message = "title长度不能超过100")
        String title,
        @NotBlank(message = "dataSourceType不能为空")
        @Pattern(regexp = "SQL|API", message = "dataSourceType只允许SQL或API")
        String dataSourceType,
        @NotBlank(message = "dataDefinition不能为空")
        @Size(max = 4000, message = "dataDefinition长度不能超过4000")
        String dataDefinition,
        @NotBlank(message = "chartType不能为空")
        @Pattern(regexp = "kpi|line|bar|table", message = "chartType只允许kpi/line/bar/table")
        String chartType,
        @Size(max = 8000, message = "chartOptions长度不能超过8000")
        String chartOptions,
        @Size(max = 8000, message = "filterSchema长度不能超过8000")
        String filterSchema,
        @Size(max = 200, message = "defaultOrderBy长度不能超过200")
        String defaultOrderBy,
        @Size(max = 500, message = "positionJson长度不能超过500")
        String positionJson,
        @Min(value = 0, message = "refreshInterval不能为负")
        @Max(value = 86400, message = "refreshInterval不能超过86400秒")
        Integer refreshInterval,
        @Size(max = 64, message = "proposalId长度不能超过64")
        String proposalId) {
}
