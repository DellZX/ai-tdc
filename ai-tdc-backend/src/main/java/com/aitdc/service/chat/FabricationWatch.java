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

    /** 流中零调用检测游标：从该偏移起统计新增文本的大数值（纠偏后重置到新回答起点）。 */
    private final AtomicInteger zeroCallScanPos = new AtomicInteger();

    /** 流中已累计的大数值个数（纠偏后清零，只统计纠偏后的新回答）。 */
    private final AtomicInteger significantCount = new AtomicInteger();

    /** 本轮是否已确认发生过真实工具调用（确认后停止流中零调用检测，正常回答不受影响）。 */
    private final AtomicBoolean toolCalled = new AtomicBoolean(false);

    public FabricationWatch(String userMessage, boolean ragInjected) {
        this.userMessage = userMessage;
        this.ragInjected = ragInjected;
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
     * 纠偏重试后重置流中零调用检测状态：游标跳到新回答起点、计数清零，
     * 只统计纠偏后新增文本（纠偏后的回答同样要过零调用检测）。
     */
    public void resetZeroCallStreamScan(int newStartOffset) {
        zeroCallScanPos.set(newStartOffset);
        significantCount.set(0);
    }
}
