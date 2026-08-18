package com.aitdc.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 创建/更新知识库请求 DTO。
 *
 * @param name        知识库名称
 * @param description 描述
 * @param scope       作用域(personal/team)
 * @param icon        图标
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record CreateKbRequest(
        @NotBlank(message = "name不能为空")
        @Size(max = 100, message = "name长度不能超过100")
        String name,
        @Size(max = 500, message = "description长度不能超过500")
        String description,
        @Size(max = 20, message = "scope长度不能超过20")
        String scope,
        @Size(max = 20, message = "icon长度不能超过20")
        String icon) {
}
