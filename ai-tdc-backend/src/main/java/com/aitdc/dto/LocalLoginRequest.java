package com.aitdc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 本地登录请求 DTO。
 *
 * <p>注意：请求体不使用 {@code @JsonNaming(SnakeCaseStrategy)}。运行时 ObjectMapper
 * 忽略该注解（已实测），请求 DTO 按 Java 字段名(camelCase)绑定，前端 POST 体用 camelCase。</p>
 *
 * @param email    邮箱
 * @param password 密码
 */
public record LocalLoginRequest(
        @NotBlank(message = "email不能为空")
        @Size(max = 100, message = "email长度不能超过100")
        String email,
        @NotBlank(message = "password不能为空")
        @Size(max = 100, message = "password长度不能超过100")
        String password) {
}
