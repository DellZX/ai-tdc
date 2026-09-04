package com.aitdc.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 自建表请求。
 *
 * @param tableName 表名（仅小写字母/数字/下划线，且以字母开头；强制 user_ 前缀降低与系统表冲突概率）
 * @param columns   列定义列表
 */
public record TableCreateRequest(
        @NotBlank(message = "表名不能为空")
        @Size(max = 64, message = "表名长度不能超过64")
        @Pattern(regexp = "^user_[a-z0-9_]*$", message = "表名必须以 user_ 开头，且只能由小写字母/数字/下划线组成")
        String tableName,
        @NotEmpty(message = "至少需要一列")
        List<@Valid TableColumnDef> columns) {
}