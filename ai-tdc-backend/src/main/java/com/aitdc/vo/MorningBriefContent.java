package com.aitdc.vo;

/**
 * 早报内容 VO。
 *
 * <p>承载 InnovationContentService 生成的早报内容,包含日期(中文格式)与 Markdown 文本内容。</p>
 */
public record MorningBriefContent(String date, String content) {
}
