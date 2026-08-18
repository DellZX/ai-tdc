package com.aitdc.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 默认通知请求(发送到 feishu.notify-email)。
 *
 * @param text 文本内容
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record NotifyRequest(
        @NotBlank(message = "text不能为空")
        @Size(max = 4000, message = "text长度不能超过4000")
        String text) {
}
