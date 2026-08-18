package com.aitdc.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 邮箱验证码请求 DTO。
 *
 * @param email 邮箱(后缀必须是 @taihe.com)
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record EmailCaptchaRequest(
        @NotBlank(message = "email不能为空")
        @Size(max = 100, message = "email长度不能超过100")
        @Pattern(regexp = "^[^\\s@]+@taihe\\.com$", message = "邮箱后缀必须是 @taihe.com")
        String email) {
}
