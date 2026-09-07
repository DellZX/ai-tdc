package com.aitdc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 发送消息请求。
 *
 * <p>注意：请求体使用 camelCase。运行时 ObjectMapper 忽略
 * {@code @JsonNaming(SnakeCaseStrategy)} 注解（已实测），请求 DTO 按 Java
 * 字段名(camelCase)绑定，前端 POST 体须使用 {@code receiveIdType}/{@code receiveId}。</p>
 *
 * @param receiveIdType 接收者 ID 类型: open_id / user_id / email
 * @param receiveId     接收者 ID
 * @param text          文本内容
 */
public record SendMessageRequest(
        @NotBlank(message = "receiveIdType不能为空")
        @Pattern(regexp = "^(open_id|user_id|email)$", message = "receiveIdType只支持 open_id、user_id、email")
        String receiveIdType,
        @NotBlank(message = "receiveId不能为空")
        @Size(max = 100, message = "receiveId长度不能超过100")
        String receiveId,
        @NotBlank(message = "text不能为空")
        @Size(max = 4000, message = "text长度不能超过4000")
        String text) {
}
