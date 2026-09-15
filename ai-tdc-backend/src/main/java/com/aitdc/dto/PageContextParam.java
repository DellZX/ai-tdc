package com.aitdc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 页面上下文创建/更新请求。
 *
 * @param pageRoute 前端路由路径（如 /lab/dmh-data/track-mkt-kpi/new）
 * @param pageName  页面名称
 * @param pageDesc  页面功能说明（注入 system prompt 的主体）
 * @param dataHint  数据口径提示（可空）
 *
 * @author ai-tdc
 * @date 2026-09-15
 */
public record PageContextParam(
        @NotBlank(message = "pageRoute不能为空")
        @Size(max = 200, message = "pageRoute长度不能超过200")
        String pageRoute,
        @NotBlank(message = "pageName不能为空")
        @Size(max = 100, message = "pageName长度不能超过100")
        String pageName,
        @NotBlank(message = "pageDesc不能为空")
        @Size(max = 1000, message = "pageDesc长度不能超过1000")
        String pageDesc,
        @Size(max = 1000, message = "dataHint长度不能超过1000")
        String dataHint) {
}
