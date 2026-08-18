package com.aitdc.eval;

import java.util.List;

/**
 * 评测报告对比结果。
 *
 * <p>用于对比当前报告与基线报告的差异，识别回归（regressions）与改进（improvements）。</p>
 *
 * @param baselineSuiteName  基线 suite 名称
 * @param currentSuiteName   当前 suite 名称
 * @param deltaCoverage      覆盖率差值（current - baseline，正值=改进，负值=回归）
 * @param deltaPassRate      通过率差值（current - baseline）
 * @param deltaLatencyMs     延迟差值（current - baseline，正值=变慢）
 * @param regressions        回归用例 id 列表（之前通过现在失败，或覆盖率下降）
 * @param improvements       改进用例 id 列表（之前失败现在通过，或覆盖率上升）
 * @param addedCases         新增用例 id 列表（基线没有当前有）
 * @param removedCases       移除用例 id 列表（基线有当前没有）
 * @param caseDiffs          每条用例的对比明细
 */
public record EvalCompareResult(
        String baselineSuiteName,
        String currentSuiteName,
        double deltaCoverage,
        double deltaPassRate,
        double deltaLatencyMs,
        List<String> regressions,
        List<String> improvements,
        List<String> addedCases,
        List<String> removedCases,
        List<CaseDiff> caseDiffs) {

    /**
     * 单条用例的对比明细。
     *
     * @param id                用例 id
     * @param baselinePassed    基线是否通过（null 表示基线没有此用例）
     * @param currentPassed     当前是否通过（null 表示当前没有此用例）
     * @param baselineCoverage  基线覆盖率
     * @param currentCoverage   当前覆盖率
     * @param deltaCoverage     覆盖率差值
     * @param status            状态：regression / improvement / unchanged / added / removed
     */
    public record CaseDiff(
            String id,
            Boolean baselinePassed,
            Boolean currentPassed,
            double baselineCoverage,
            double currentCoverage,
            double deltaCoverage,
            String status) {
    }
}
