package com.aitdc.rag;

import com.github.houbb.opencc4j.util.ZhConverterUtil;
import org.springframework.stereotype.Component;

/**
 * 中文文本归一化组件：繁体 → 简体（基于 OpenCC 标准词典，词汇级转换）。
 *
 * <p>背景：知识库为纯向量检索（无分词/BM25），文档与查询在 embedding 前没有任何
 * 繁简归一化环节。当文档是繁体、用户提问是简体（或反之）时，两段文本在向量空间
 * 语义对齐度下降，导致召回差甚至检索不到。本组件是全项目唯一的繁简转换入口，
 * 在以下位置接入（对已是简体的文本幂等，故无条件全量转换，不做繁体检测）：</p>
 * <ul>
 *   <li>导入侧：{@code RagService.uploadTextToKb} / {@code uploadText}，解析完成后、切片前；</li>
 *   <li>查询侧：{@code RagService.retrieve}，query 向量化之前；</li>
 *   <li>重索引侧：{@code RagService.reindexFile}，存量繁体分块重灌时归一化。</li>
 * </ul>
 *
 * @author ai-tdc
 * @date 2026-10-21
 */
@Component
public class ChineseTextNormalizer {

    /**
     * 繁体转简体。
     *
     * <p>null/空串原样返回；opencc4j 转换异常时兜底返回原文，
     * 保证归一化失败不阻断上传/检索主链路。</p>
     *
     * @param text 原始文本（可为 null）
     * @return 简体文本；入参为 null 时返回 null
     */
    public String toSimple(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        try {
            return ZhConverterUtil.toSimple(text);
        } catch (Exception e) {
            // 转换失败兜底返回原文：归一化是增强项，不能因词典异常阻断主流程
            return text;
        }
    }
}
