package com.aitdc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 创建/更新看板请求 DTO。
 *
 * <p>请求体按 Java 字段名(camelCase)绑定（对齐 CreateKbRequest 的实测结论）。</p>
 *
 * @param name        看板名称
 * @param description 描述
 * @param layoutJson  全局布局 JSON（更新时可选，创建时忽略）
 */
public record DashboardSaveRequest(
        @NotBlank(message = "name不能为空")
        @Size(max = 100, message = "name长度不能超过100")
        String name,
        @Size(max = 500, message = "description长度不能超过500")
        String description,
        @Size(max = 20000, message = "layoutJson长度不能超过20000")
        String layoutJson) {
}
