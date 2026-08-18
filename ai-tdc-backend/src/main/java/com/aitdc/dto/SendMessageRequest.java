package com.aitdc.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 发送消息请求。
 *
 * @param receiveIdType 接收者 ID 类型: open_id / user_id / email
 * @param receiveId     接收者 ID
 * @param text          文本内容
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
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
