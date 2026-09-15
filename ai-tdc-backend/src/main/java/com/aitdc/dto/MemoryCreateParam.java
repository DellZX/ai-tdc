package com.aitdc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 经验规则创建请求（管理页手动新增）。
 *
 * @param title       规则标题（一句话概括）
 * @param content     规则内容（遇到什么情况按什么方式处理）
 * @param triggerDesc 触发条件（什么情况下直接按该规则执行）
 *
 * @author ai-tdc
 * @date 2026-09-15
 */
public record MemoryCreateParam(
        @NotBlank(message = "title不能为空")
        @Size(max = 200, message = "title长度不能超过200")
        String title,
        @NotBlank(message = "content不能为空")
        @Size(max = 2000, message = "content长度不能超过2000")
        String content,
        @Size(max = 500, message = "triggerDesc长度不能超过500")
        String triggerDesc) {
}
