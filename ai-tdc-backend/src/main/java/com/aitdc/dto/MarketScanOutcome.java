package com.aitdc.dto;

/**
 * 市场技能扫描处置：候选 + 安检结论的配对（入库阶段按结论分流新增/刷新/驳回）。
 *
 * @param candidate 市场技能候选
 * @param verdict   安检结论
 *
 * @author ai-tdc
 * @date 2026-09-23
 */
public record MarketScanOutcome(MarketSkillCandidate candidate, ScanVerdict verdict) {
}
