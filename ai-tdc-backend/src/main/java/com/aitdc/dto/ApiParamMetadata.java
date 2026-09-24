package com.aitdc.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

/**
 * center-data 接口单个参数的反射元数据（对应 /backend/api-metadata/list 返回项的 params 元素）。
 *
 * @author ai-tdc
 * @date 2026-09-24
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record ApiParamMetadata(
        String name,
        String in,
        String type,
        boolean required,
        String defaultValue,
        String description,
        String javaType) {
}
