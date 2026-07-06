package com.aitdc.controller.agent;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 数据分析 Agent 请求体。
 *
 * @param query 用户的数据分析问题
 * @param analysisType 分析类型：overview（概览）、trend（趋势）、comparison（对比）、anomaly（异常检测）
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
public record DataAnalysisRequest(
    @NotBlank(message = "查询内容不能为空")
    String query,

    @JsonProperty("analysis_type")
    @Size(max = 50, message = "分析类型长度不能超过50")
    String analysisType
) {
}
