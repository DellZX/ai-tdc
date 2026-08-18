package com.aitdc.vo;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 按 turnId 重放某次 turn 的结果。
 *
 * @param originalTurnId     原 turn id
 * @param replayTurnId       重放生成的新 turn id（避免污染原会话事件流）
 * @param originalMessage    原 turn 的用户消息（从 message_user 事件取）
 * @param originalPreset     原 turn 的预设名（从 step_started 事件取）
 * @param originalAnswer     原 turn 的 assistant 回答（从 assistant_message 事件取）
 * @param replayedAnswer     重放后新的 assistant 回答
 * @param replayedAt         重放时间
 * @param latencyMs          重放耗时毫秒
 * @param presetUsed         重放实际使用的预设名（可能是 presetOverride 或原始 preset）
 * @param originalEvents     原 turn 全部事件轨迹（供前端展示完整对比）
 * @param identical          新旧回答是否完全一致
 * @param diffSummary        差异摘要（如长度差、关键词变化），可空
 */
public record TurnReplayResultVo(
        String originalTurnId,
        String replayTurnId,
        String originalMessage,
        String originalPreset,
        String originalAnswer,
        String replayedAnswer,
        LocalDateTime replayedAt,
        long latencyMs,
        String presetUsed,
        List<EventVo> originalEvents,
        boolean identical,
        String diffSummary) {
}
