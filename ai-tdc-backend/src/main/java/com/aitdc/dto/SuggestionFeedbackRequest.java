package com.aitdc.dto;

import java.util.List;

/**
 * 建议词曝光/点击上报请求（fire-and-forget，前端不等待结果）。
 *
 * <p>按 content 而非 id 记录：AI 生成的词没有表主键，content 是唯一稳定键，
 * 曝光集（seen）与点击集（clicked）都存内容字符串。</p>
 *
 * @param shownContents  本次展示的建议词内容列表（换一批/刷新后各报一次）
 * @param clickedContent 被点击的建议词内容（可空）
 *
 * @author ai-tdc
 * @date 2026-10-27
 */
public record SuggestionFeedbackRequest(List<String> shownContents, String clickedContent) {
}
