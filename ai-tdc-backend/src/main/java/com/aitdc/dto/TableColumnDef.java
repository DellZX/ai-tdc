package com.aitdc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 自建表列定义。
 *
 * @param name        列名（仅小写字母/数字/下划线，且以字母开头）
 * @param type        列类型（白名单：int/bigint/varchar/text/date/timestamp/decimal/numeric/boolean）
 * @param length      仅 varchar/decimal 需要，数字长度（1~1000）
 * @param notNull     是否 NOT NULL
 * @param primaryKey  是否主键（同一张表最多一列）
 */
public record TableColumnDef(
        @NotBlank(message = "列名不能为空")
        @Size(max = 64, message = "列名长度不能超过64")
        @Pattern(regexp = "^[a-z][a-z0-9_]*$", message = "列名只能由小写字母/数字/下划线组成且以字母开头")
        String name,
        @NotBlank(message = "列类型不能为空")
        @Size(max = 20, message = "列类型长度不能超过20")
        String type,
        @Positive(message = "长度必须是正整数")
        Integer length,
        Boolean notNull,
        Boolean primaryKey) {
}