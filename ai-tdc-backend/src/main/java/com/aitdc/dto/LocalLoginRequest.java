package com.aitdc.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 本地登录请求 DTO。
 *
 * @param email    邮箱
 * @param password 密码
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record LocalLoginRequest(
        @NotBlank(message = "email不能为空")
        @Size(max = 100, message = "email长度不能超过100")
        String email,
        @NotBlank(message = "password不能为空")
        @Size(max = 100, message = "password长度不能超过100")
        String password) {
}
