package com.aitdc.runtime.chat;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 长会话压缩配置。
 *
 * <p>触发策略：当会话历史条数超过 {@link #triggerThreshold} 时，
 * 把前 {@link #compactWindow} 条用 LLM 压缩为摘要，保留最近 {@link #keepRecent} 条原文。
 * 摘要写入 Redis 缓存避免每轮重算，下次触发条件：新增 history 条数 >= {@link #newTurnsToRecompact}。</p>
 *
 * @author ai-tdc
 * @date 2026-08-17
 */
@Component
@ConfigurationProperties(prefix = "ai.tdc.chat.compaction")
public class ChatHistoryCompactionProperties {

    /** 触发阈值：历史条数超过此值才考虑压缩 */
    private int triggerThreshold = 12;

    /** 压缩窗口：每次压缩时取前多少条做摘要 */
    private int compactWindow = 8;

    /** 保留最近 N 条原文不压缩 */
    private int keepRecent = 6;

    /** 自上次压缩后新增多少条再次触发压缩 */
    private int newTurnsToRecompact = 4;

    /** 摘要单条最大字符数（防止超长摘要） */
    private int summaryMaxChars = 1500;

    public int getTriggerThreshold() {
        return triggerThreshold;
    }

    public void setTriggerThreshold(int triggerThreshold) {
        this.triggerThreshold = triggerThreshold;
    }

    public int getCompactWindow() {
        return compactWindow;
    }

    public void setCompactWindow(int compactWindow) {
        this.compactWindow = compactWindow;
    }

    public int getKeepRecent() {
        return keepRecent;
    }

    public void setKeepRecent(int keepRecent) {
        this.keepRecent = keepRecent;
    }

    public int getNewTurnsToRecompact() {
        return newTurnsToRecompact;
    }

    public void setNewTurnsToRecompact(int newTurnsToRecompact) {
        this.newTurnsToRecompact = newTurnsToRecompact;
    }

    public int getSummaryMaxChars() {
        return summaryMaxChars;
    }

    public void setSummaryMaxChars(int summaryMaxChars) {
        this.summaryMaxChars = summaryMaxChars;
    }
}
