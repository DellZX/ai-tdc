package com.aitdc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 默认通知请求(发送到 feishu.notify-email)。
 *
 * <p>注意：请求体不使用 {@code @JsonNaming(SnakeCaseStrategy)}。运行时 ObjectMapper
 * 忽略该注解（已实测），请求 DTO 按 Java 字段名(camelCase)绑定，前端 POST 体用 camelCase。</p>
 *
 * @param text 文本内容
 */
public record NotifyRequest(
        @NotBlank(message = "text不能为空")
        @Size(max = 4000, message = "text长度不能超过4000")
        String text) {
}
