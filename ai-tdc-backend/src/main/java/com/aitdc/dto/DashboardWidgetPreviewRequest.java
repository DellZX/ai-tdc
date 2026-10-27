package com.aitdc.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/**
 * 卡片提案预览取数请求 DTO：卡片定义（未保存）+ 取数参数。
 *
 * @param widget 卡片定义（title/dataSourceType/dataDefinition/chartType/filterSchema/defaultOrderBy）
 * @param data   取数参数（过滤器值 + 预览分页，可空）
 */
public record DashboardWidgetPreviewRequest(
        @NotNull(message = "widget不能为空")
        @Valid
        DashboardWidgetSaveRequest widget,
        @Valid
        WidgetDataRequest data) {
}
