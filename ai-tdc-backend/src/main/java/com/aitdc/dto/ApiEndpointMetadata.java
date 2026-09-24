package com.aitdc.dto;

import java.util.List;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

/**
 * center-data 单个接口端点的反射元数据（对应 /backend/api-metadata/list 返回项）。
 *
 * @author ai-tdc
 * @date 2026-09-24
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record ApiEndpointMetadata(
        String pattern,
        String httpMethod,
        String controllerMethod,
        List<ApiParamMetadata> params) {
}
