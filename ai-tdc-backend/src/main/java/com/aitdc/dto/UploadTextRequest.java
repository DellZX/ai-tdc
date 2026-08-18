package com.aitdc.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 上传文本请求 DTO。
 *
 * @param content  文本内容
 * @param filename 文件名
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record UploadTextRequest(
        @NotBlank(message = "content不能为空")
        @Size(max = 20000, message = "content长度不能超过20000")
        String content,
        @NotBlank(message = "filename不能为空")
        @Size(max = 255, message = "filename长度不能超过255")
        String filename) {
}
