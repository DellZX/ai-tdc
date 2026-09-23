package com.aitdc.dto;

/**
 * Skill 草稿 LLM 质量评审结果（Judge 评分）。
 *
 * <p>四个维度各 0-5 分，total 为总分（0-20）：
 * 总分 ≥14 保留为 Skill 草稿，8~13 降级为经验规则草稿，&lt;8 丢弃。</p>
 *
 * @param reuse         复用价值得分
 * @param specificity   步骤具体性得分
 * @param authenticity  真实性得分（工具名是否真实存在、示例是否取自真实对话）
 * @param completeness  完整性得分（边界条件/异常处理/输入输出说明）
 * @param total         总分（0-20）
 * @param reason        一句话总评
 *
 * @author ai-tdc
 * @date 2026-09-23
 */
public record SkillJudgeResult(int reuse, int specificity, int authenticity,
                               int completeness, int total, String reason) {

    /** 评审调用失败时的兜底结果（total=0，调用方按降级处理） */
    public static SkillJudgeResult empty() {
        return new SkillJudgeResult(0, 0, 0, 0, 0, "评审调用失败");
    }
}
