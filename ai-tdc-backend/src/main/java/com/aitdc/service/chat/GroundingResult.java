package com.aitdc.service.chat;

import java.util.List;

/**
 * 数字溯源（grounding）校验结果：把回答中的数值与真实工具返回的数值集合比对后的统计。
 *
 * <p>非阻断指标：只落 {@code grounding_check} 事件供观测与回归，不改变主链路返回。</p>
 *
 * @param checkedCount          参与比对的回答侧数字总数（已剔除年份等白名单）
 * @param smallSuspiciousCount  未溯源成功的小数字个数（&lt;100，多为序号/TopN/近N天等结构性噪声，参考价值低）
 * @param significantSuspiciousCount 未溯源成功的大数字个数（≥100 或千分位/小数，编造风险高，核心指标）
 * @param significantSamples    未溯源成功的大数字样例（最多 8 个，便于人工核对）
 *
 * @author ai-tdc
 * @date 2026-10-17
 */
public record GroundingResult(
        int checkedCount,
        int smallSuspiciousCount,
        int significantSuspiciousCount,
        List<String> significantSamples) {

    /** 无工具返回时的空结果（回答侧数字全部记为可疑？不——空结果仅在零工具调用时出现，此时用零调用检测另行判定，这里恒返回全零）。 */
    public static GroundingResult empty() {
        return new GroundingResult(0, 0, 0, List.of());
    }
}
