package com.aitdc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 悬浮球功能点保存请求（新增/编辑共用，id 为空即新增）。
 *
 * <p>请求体按 Java camelCase 序列化（与 ChatRequest 同风格，
 * 运行时 ObjectMapper 未启用 snake_case）。</p>
 *
 * @param id          主键，编辑时必传，新增不传
 * @param actionKey   唯一标识，kebab-case
 * @param name        展示名称
 * @param icon        antd 图标名
 * @param color       主题色
 * @param actionType  动作类型：ai_session / human_bridge / link
 * @param actionConfig 类型化配置 JSON 字符串（Service 层校验合法性与必填字段）
 * @param sortOrder   排序，小的靠前
 * @param enabled     启用状态
 *
 * @author ai-tdc
 * @date 2026-10-21
 */
public record FabActionSaveRequest(
        Long id,
        @NotBlank(message = "actionKey不能为空")
        @Pattern(regexp = "^[a-z0-9][a-z0-9-]{1,63}$",
                 message = "actionKey只能包含小写字母/数字/连字符，2-64位，且以字母或数字开头")
        String actionKey,
        @NotBlank(message = "name不能为空")
        @Size(max = 50, message = "name长度不能超过50")
        String name,
        @Size(max = 100, message = "icon长度不能超过100")
        String icon,
        @Size(max = 20, message = "color长度不能超过20")
        String color,
        @NotBlank(message = "actionType不能为空")
        @Pattern(regexp = "^(ai_session|human_bridge|link)$",
                 message = "actionType只能是 ai_session / human_bridge / link")
        String actionType,
        @Size(max = 4000, message = "actionConfig长度不能超过4000")
        String actionConfig,
        Integer sortOrder,
        Boolean enabled) {
}
