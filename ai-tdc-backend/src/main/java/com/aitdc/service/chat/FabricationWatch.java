package com.aitdc.service.chat;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 一轮流式生成的编造防线监听状态（每轮 send() 创建一份，随 attemptStream 传递）。
 *
 * <p>承载流中伪调用检测需要的游标与纠偏额度：扫描游标避免每帧全文重复扫描，
 * 纠偏计数限制断流重跑次数，重试起点供收尾 grounding 只校验纠偏后的新回答。</p>
 *
 * @author ai-tdc
 * @date 2026-10-17
 */
public class FabricationWatch {

    /** 本轮用户原始消息（零调用编造检测需要判断数据类意图）。 */
    private final String userMessage;

    /** 本轮是否注入了 RAG 参考资料（注入后回答引用文档数据合法，跳过零调用检测）。 */
    private final boolean ragInjected;

    /** 流中检测扫描游标：上次已扫描到的偏移（保留一个特征词长度的重叠窗口）。 */
    private final AtomicInteger scanOffset = new AtomicInteger();

    /** 已执行的纠偏重试次数（纠偏额度扣减用）。 */
    private final AtomicInteger correctionCount = new AtomicInteger();

    /** 纠偏重试后新回答的起始偏移（grounding 校验起点；未发生纠偏时为 0 即全文校验）。 */
    private volatile int retryStartOffset = 0;

    /** 本轮是否发生过伪调用拦截（事件落库标注用）。 */
    private volatile boolean intercepted = false;

    /**
     * 流中零调用检测扫描基线：检测从该偏移起对累积文本全量重扫（v3，非增量推进）。
     * 初始为 0（全文），纠偏重试后由调用方重置到新回答起点。
     */
    private final AtomicInteger zeroCallScanPos = new AtomicInteger();

    /** 流中已累计的大数值个数（v3 起为"剥离 thinking 后的绝对值"，每帧全量重算替换）。 */
    private final AtomicInteger significantCount = new AtomicInteger();

    /** 本轮是否已确认发生过真实工具调用（确认后停止流中零调用检测，正常回答不受影响）。 */
    private final AtomicBoolean toolCalled = new AtomicBoolean(false);

    /**
     * 历史溯源数字集（归一化后的字符串集合）：从本轮之前的历史消息（user+assistant）提取。
     * 零调用检测时数字命中该集合 → 视为引用历史真实数据，豁免编造计数；
     * 查无出处的新数字才计入拦截判定（2026-10-21 事故：第三轮纯总结被误拦后引发全量重查）。
     */
    private volatile java.util.Set<String> historyNumbers = java.util.Set.of();

    public FabricationWatch(String userMessage, boolean ragInjected) {
        this.userMessage = userMessage;
        this.ragInjected = ragInjected;
    }

    public java.util.Set<String> getHistoryNumbers() {
        return historyNumbers;
    }

    public void setHistoryNumbers(java.util.Set<String> historyNumbers) {
        this.historyNumbers = historyNumbers != null ? historyNumbers : java.util.Set.of();
    }

    /** 数字（归一化字符串）是否能在历史消息中溯源到出处 */
    public boolean isGroundedInHistory(String normalizedNumber) {
        return historyNumbers.contains(normalizedNumber);
    }

    public String getUserMessage() {
        return userMessage;
    }

    public boolean isRagInjected() {
        return ragInjected;
    }

    public AtomicInteger getScanOffset() {
        return scanOffset;
    }

    public AtomicInteger getCorrectionCount() {
        return correctionCount;
    }

    public int getRetryStartOffset() {
        return retryStartOffset;
    }

    public void setRetryStartOffset(int retryStartOffset) {
        this.retryStartOffset = retryStartOffset;
    }

    public boolean isIntercepted() {
        return intercepted;
    }

    public void markIntercepted() {
        this.intercepted = true;
    }

    public AtomicInteger getZeroCallScanPos() {
        return zeroCallScanPos;
    }

    public AtomicInteger getSignificantCount() {
        return significantCount;
    }

    public boolean isToolCalled() {
        return toolCalled.get();
    }

    public void markToolCalled() {
        toolCalled.set(true);
    }

    /**
     * 纠偏重试后重置流中零调用检测状态：基线跳到新回答起点、计数清零。
     * v3 全量重扫模式下，后续每帧从新基线整体重扫，纠偏前的内容不再参与计数。
     */
    public void resetZeroCallStreamScan(int newStartOffset) {
        zeroCallScanPos.set(newStartOffset);
        significantCount.set(0);
    }
}
