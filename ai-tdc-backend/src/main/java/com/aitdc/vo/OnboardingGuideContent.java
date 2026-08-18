package com.aitdc.vo;

/**
 * 入职引导内容 VO。
 *
 * <p>承载 InnovationContentService 生成的入职引导内容,包含主题 key、主题中文标签与
 * Markdown 文本内容。</p>
 */
public record OnboardingGuideContent(String topic, String topicLabel, String content) {
}
