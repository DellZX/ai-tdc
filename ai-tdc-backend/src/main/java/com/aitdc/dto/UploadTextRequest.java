package com.aitdc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 上传文本请求 DTO。
 *
 * <p>注意：请求体不使用 {@code @JsonNaming(SnakeCaseStrategy)}。运行时 ObjectMapper
 * 忽略该注解（已实测），请求 DTO 按 Java 字段名(camelCase)绑定，前端 POST 体用 camelCase。</p>
 *
 * @param content  文本内容
 * @param filename 文件名
 */
public record UploadTextRequest(
        @NotBlank(message = "content不能为空")
        @Size(max = 20000, message = "content长度不能超过20000")
        String content,
        @NotBlank(message = "filename不能为空")
        @Size(max = 255, message = "filename长度不能超过255")
        String filename) {
}
