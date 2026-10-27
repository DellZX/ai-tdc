package com.aitdc.dto;

import java.time.LocalDateTime;

import com.aitdc.model.DashboardWidget;

/**
 * 看板列表项（列表页缩略卡片）。
 *
 * 在看板基础信息之上附带卡片统计与预览卡片：前端列表页只渲染
 * 缩略图（previewWidget 的首次取数预览），完整内容点击卡片进详情页。
 *
 * @author ai-tdc
 * @date 2026-10-26
 */
public record DashboardListItem(
        Long id,
        Long ownerUserId,
        String name,
        String description,
        Integer status,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        /** 看板下卡片总数（缩略卡片角标展示） */
        int widgetCount,
        /** 预览卡片：第一个非 table 类型卡片（null 表示无可缩略卡片，前端展示占位） */
        DashboardWidget previewWidget) {
}
