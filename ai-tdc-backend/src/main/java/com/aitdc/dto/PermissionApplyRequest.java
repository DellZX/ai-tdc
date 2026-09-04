package com.aitdc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 原表只读权限申请请求。
 *
 * @param tableName 目标表名（仅小写字母/数字/下划线，且以字母开头）
 * @param purpose   申请用途说明
 */
public record PermissionApplyRequest(
        @NotBlank(message = "表名不能为空")
        @Size(max = 100, message = "表名长度不能超过100")
        @jakarta.validation.constraints.Pattern(
                regexp = "^[a-z][a-z0-9_]*$",
                message = "表名只能由小写字母/数字/下划线组成且以字母开头")
        String tableName,
        @Size(max = 500, message = "用途说明长度不能超过500")
        String purpose) {
}