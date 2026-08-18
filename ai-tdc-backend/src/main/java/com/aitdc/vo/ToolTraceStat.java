package com.aitdc.vo;

/**
 * 工具调用聚合统计结果（按 tool_name 维度）。
 *
 * <p>由 {@code McpToolLogMapper.selectToolStats} 通过 SQL 聚合产出，
 * 直接映射到 VO，避免 Service 层二次包装。</p>
 *
 * @param toolName           工具名称
 * @param totalCalls         总调用次数
 * @param failedCalls        失败次数（status=error）
 * @param failureRate        失败率（百分比，0~100，保留 2 位小数）
 * @param avgDurationMs      平均耗时（毫秒）
 * @param maxDurationMs      最大耗时（毫秒）
 * @param p95DurationMs      P95 耗时（毫秒，PERCENTILE_CONT 0.95）
 * @param paramMissingRate   参数缺失率（百分比，input_params 为空/{} /null 的占比）
 */
public record ToolTraceStat(
        String toolName,
        long totalCalls,
        long failedCalls,
        double failureRate,
        double avgDurationMs,
        long maxDurationMs,
        double p95DurationMs,
        double paramMissingRate) {
}
