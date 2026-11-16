package com.aitdc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 看板定时推送配置保存请求 DTO。
 *
 * @param id         配置 id（空=新建，非空=更新）
 * @param dashboardId 看板 id
 * @param taskName   任务名（展示用）
 * @param cronExpr   Spring Cron 表达式（如 0 0 9 * * *）
 * @param receiveType 接收类型：chat=群 / open_id=个人
 * @param receiveId  群 chat_id 或个人 open_id
 * @param aiComment  是否生成 AI 点评
 * @param widgetIds  参与推送的卡片 id 集合（逗号分隔；空=全部卡片）
 * @param enabled    是否启用
 */
public record DashboardPushConfigRequest(
        Long id,
        Long dashboardId,
        @NotBlank(message = "任务名不能为空")
        @Size(max = 100, message = "任务名不能超过100字")
        String taskName,
        @NotBlank(message = "推送频率不能为空")
        @Size(max = 50, message = "cron表达式不能超过50字符")
        String cronExpr,
        @NotBlank(message = "接收类型不能为空")
        @Pattern(regexp = "chat|open_id", message = "接收类型只允许chat或open_id")
        String receiveType,
        @NotBlank(message = "接收对象不能为空")
        @Size(max = 64, message = "接收对象id不能超过64字符")
        String receiveId,
        Boolean aiComment,
        @Size(max = 500, message = "卡片id集合不能超过500字符")
        String widgetIds,
        Boolean enabled) {
}
