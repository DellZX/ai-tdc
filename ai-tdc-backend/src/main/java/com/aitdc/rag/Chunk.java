package com.aitdc.rag;

/**
 * 文本切块结果。
 *
 * <p>由 MarkdownChunker 切分原文后产出,承载块文本、所属标题路径(如 "公司介绍 > 组织架构")、
 * 在原文中的起始与结束字符偏移。</p>
 *
 * @param content     块文本
 * @param heading     所属标题路径(如 "公司介绍 > 组织架构"),无标题时为空串
 * @param startOffset 在原文中的起始字符偏移
 * @param endOffset   在原文中的结束字符偏移
 */
public record Chunk(String content, String heading, int startOffset, int endOffset) {
}
