package com.aitdc.dto;

import java.time.LocalDateTime;

/**
 * 自省报告用户明细中的单条问题统计（确定性聚合结果，非 LLM 产出）。
 *
 * <p>归属规则：会话内两个相邻用户提问之间的工具调用/纠偏拦截事件，
 * 按发生时间归属到前一个提问。</p>
 *
 * @author ai-tdc
 * @date 2026-11-11
 */
public class ReflectionQuestionStat {

    /** 提问用户 id */
    private Integer userId;
    /** 问题原文（截断） */
    private String text;
    /** 提问时间（区间归属起点） */
    private LocalDateTime time;
    /** 该问题触发的工具调用次数 */
    private int toolCalls;
    /** 其中失败的调用次数 */
    private int failedCalls;
    /** 该问题触发的纠偏拦截事件次数（fabrication_guard） */
    private int guardEvents;
    /** 问题标签：工具试错/纠偏拦截/重复提问 */
    private java.util.List<String> tags = new java.util.ArrayList<>();

    public Integer getUserId() {
        return userId;
    }

    public void setUserId(Integer userId) {
        this.userId = userId;
    }

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text;
    }

    public LocalDateTime getTime() {
        return time;
    }

    public void setTime(LocalDateTime time) {
        this.time = time;
    }

    public int getToolCalls() {
        return toolCalls;
    }

    public void setToolCalls(int toolCalls) {
        this.toolCalls = toolCalls;
    }

    public int getFailedCalls() {
        return failedCalls;
    }

    public void setFailedCalls(int failedCalls) {
        this.failedCalls = failedCalls;
    }

    public int getGuardEvents() {
        return guardEvents;
    }

    public void setGuardEvents(int guardEvents) {
        this.guardEvents = guardEvents;
    }

    public java.util.List<String> getTags() {
        return tags;
    }

    public void setTags(java.util.List<String> tags) {
        this.tags = tags;
    }
}
