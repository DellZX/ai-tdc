package com.aitdc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 创建定时任务请求。
 *
 * <p>注意：本 DTO 不使用 {@code @JsonNaming(SnakeCaseStrategy)}。
 * 运行时 ObjectMapper 实际忽略该注解（已实测），所有请求 DTO 均按 Java 字段名(camelCase)绑定，
 * 因此前端 POST 体须使用 {@code targetUrl}/{@code saveData}(camelCase)，否则字段为 null。</p>
 *
 * @author ai-tdc
 * @date 2026-09-04
 */
public record CreateScheduledTaskRequest(
        @NotBlank(message = "任务名称不能为空")
        @Size(max = 100, message = "任务名称最长100字符")
        String name,

        @NotBlank(message = "cron 表达式不能为空")
        @Size(max = 50, message = "cron 表达式最长50字符")
        String cron,

        @Size(max = 500, message = "目标URL最长500字符")
        String targetUrl,

        Long targetDatasetId,

        /** 是否保存抓取数据：true 入库数据沙箱，false 仅飞书推送不落库；缺省视为 true */
        Boolean saveData,

        @Size(max = 255, message = "备注最长255字符")
        String remark) {
}