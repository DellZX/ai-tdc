package com.aitdc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 导入 TDC 数据请求 DTO。
 *
 * <p>注意：请求体使用 camelCase。运行时 ObjectMapper 忽略
 * {@code @JsonNaming(SnakeCaseStrategy)} 注解（已实测），所有请求 DTO 按 Java
 * 字段名(camelCase)绑定，前端 POST 体须使用 {@code tdcUrl}/{@code tableName}。</p>
 *
 * @param tdcUrl    TDC 接口路径,必须以 /backend/ 开头
 * @param tableName 目标表名,只支持字母/数字/下划线,且必须以字母开头
 */
public record ImportTdcRequest(
        @NotBlank(message = "tdcUrl不能为空")
        @Size(max = 500, message = "tdcUrl长度不能超过500")
        @Pattern(regexp = "^/backend/.*", message = "tdcUrl必须以 /backend/ 开头")
        String tdcUrl,
        @NotBlank(message = "tableName不能为空")
        @Size(max = 100, message = "tableName长度不能超过100")
        @Pattern(regexp = "^[a-zA-Z][a-zA-Z0-9_]*$", message = "tableName只支持字母、数字和下划线，且必须以字母开头")
        String tableName) {
}
