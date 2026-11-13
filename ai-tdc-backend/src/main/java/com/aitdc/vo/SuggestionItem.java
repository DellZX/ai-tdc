package com.aitdc.vo;

/**
 * 首页建议词条目（返回给前端）。
 *
 * <p>source 区分来源：ops=运营位配置、ai=定时任务 LLM 生成，均落库（content 全局去重）。
 * pinned 表示管理端置顶（is_pinned=1 且未到期）：始终展示且前端渲染"置顶"标识，
 * 与来源是两个维度——运营位词不一定置顶。</p>
 *
 * @param id        条目 id（表主键）
 * @param content   建议词文本
 * @param source    来源：ops / ai
 * @param toolName  绑定的工具名（AI 词校验过真实存在；运营位取 capability_ref，可空）
 * @param pinned    是否管理端置顶（置顶词不受曝光/点击过滤，始终返回）
 *
 * @author ai-tdc
 * @date 2026-10-27
 */
public record SuggestionItem(Long id, String content, String source, String toolName, boolean pinned) {
}
