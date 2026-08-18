package com.aitdc.rag;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * RAG 分块策略配置。
 *
 * <p>对应 application.yml 配置前缀：{@code ai.tdc.rag.chunk}</p>
 *
 * <p>对标方案 §4.5：分块策略不能写死在 RagService 里，应该可配置可对比。
 * 默认 chunkSize=500, overlap=50, headingAware=true（Markdown 标题感知）。</p>
 *
 * @author ai-tdc
 * @date 2026-08-17
 */
@Component
@ConfigurationProperties(prefix = "ai.tdc.rag.chunk")
public class RagChunkProperties {

    /** 单块目标字符数。超过会按句子切分。默认 500，对标 OpenAI Assistants file_search 的 chunk_size。 */
    private int size = 500;

    /** 相邻块之间的重叠字符数，保证上下文连续性。默认 50（约 chunk_size 的 10%）。 */
    private int overlap = 50;

    /** 是否启用 Markdown 标题感知分块：按 #/##/### 标题切段，避免把一个章节切到两块里。 */
    private boolean headingAware = true;

    /** 单块最大字符数硬上限，防止超长段落（如代码块、表格）打爆 embedding。默认 2000。 */
    private int maxSize = 2000;

    public int getSize() {
        return size;
    }

    public void setSize(int size) {
        this.size = size;
    }

    public int getOverlap() {
        return overlap;
    }

    public void setOverlap(int overlap) {
        this.overlap = overlap;
    }

    public boolean isHeadingAware() {
        return headingAware;
    }

    public void setHeadingAware(boolean headingAware) {
        this.headingAware = headingAware;
    }

    public int getMaxSize() {
        return maxSize;
    }

    public void setMaxSize(int maxSize) {
        this.maxSize = maxSize;
    }
}
