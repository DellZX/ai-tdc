package com.aitdc.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/**
 * 建议词保存请求（新增/编辑共用，id 为空即新增）。
 *
 * <p>请求体按 Java camelCase 序列化（与 FabActionSaveRequest 同风格）。
 * 置顶规则：isPinned=1 且 pinnedDays 非空 → 置顶 N 天自动回落；
 * isPinned=1 且 pinnedDays 为空 → 永久置顶（手动关闭前一直生效）。</p>
 *
 * @param id            主键，编辑时必传，新增不传
 * @param content       建议词文本（全局唯一）
 * @param capabilityRef 绑定的真实能力（API pattern 或工具名），可空
 * @param isPinned      是否置顶：1置顶/0普通
 * @param pinnedDays    置顶天数（isPinned=1 时可选传，不传为永久置顶）
 * @param enabled       启用状态（Boolean，false 视为停用，null 视为启用）
 * @param sortOrder     排序，小的靠前
 *
 * @author ai-tdc
 * @date 2026-10-27
 */
public record SuggestionSaveRequest(
        Long id,
        @NotBlank(message = "content不能为空")
        @Size(max = 200, message = "content长度不能超过200")
        String content,
        @Size(max = 300, message = "capabilityRef长度不能超过300")
        String capabilityRef,
        @PositiveOrZero(message = "isPinned只能是0或1")
        Integer isPinned,
        @Positive(message = "pinnedDays必须是正整数")
        Integer pinnedDays,
        Boolean enabled,
        @PositiveOrZero(message = "sortOrder不能为负数")
        Integer sortOrder) {
}
