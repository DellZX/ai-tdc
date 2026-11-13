package com.aitdc.dto;

import java.util.Map;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 看板卡片取数请求 DTO。
 *
 * @param filters    过滤器值（键须在卡片 filter_schema 中声明，值按声明类型白名单校验）
 * @param pageNum    页码（表格类分页）
 * @param pageSize   每页行数（表格类分页）
 * @param sortField  用户点列头排序的字段名（仅表格类；白名单字符校验，字段不存在由 CH 报错兜底）
 * @param sortOrder  排序方向 ASC/DESC
 */
public record WidgetDataRequest(
        Map<String, String> filters,
        @Min(value = 1, message = "pageNum不能小于1")
        Integer pageNum,
        @Min(value = 1, message = "pageSize不能小于1")
        @Max(value = 200, message = "pageSize不能超过200")
        Integer pageSize,
        @Pattern(regexp = "^[a-zA-Z_\\u4e00-\\u9fa5][a-zA-Z0-9_\\u4e00-\\u9fa5]*$", message = "sortField只允许中文、字母、数字、下划线")
        @Size(max = 100, message = "sortField长度不能超过100")
        String sortField,
        @Pattern(regexp = "ASC|DESC", message = "sortOrder只允许ASC或DESC")
        String sortOrder) {
}
