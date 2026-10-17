package com.aitdc.model;

import java.util.List;

/**
 * 对话消息内容结构，对应 ai_td_chat_history.content 字段（JSONB）。
 *
 * <p>对标 OpenAI Chat Completion 的 message 结构：
 * <ul>
 *   <li>text：消息文本（必填，对应 OpenAI message.content）</li>
 *   <li>toolCalls：工具调用记录（可选，对应 OpenAI message.tool_calls）</li>
 * </ul>
 *
 * <p>纯文本消息示例：{@code {"text":"你好"}}
 * <p>含工具调用示例：{@code {"text":"查询结果...","toolCalls":[{"name":"tdc_get_chart",...}]}}
 *
 * @author ai-tdc
 * @date 2026-08-03
 */
public class ChatHistoryContent {

    /** 消息文本 */
    private String text;

    /** 工具调用记录（仅 assistant 消息可能有） */
    private List<ToolCallRecord> toolCalls;

    /**
     * 内容时间线段落（可选，仅发生过工具调用/子 agent 的回复才有）：
     * 按发生顺序交错记录文本/工具/子agent，前端历史回放据此还原与实时流一致的版式。
     * 纯文本回复不写该字段；LLM 上下文构建仍以 text/toolCalls 为准。
     */
    private List<ContentSegment> segments;

    /**
     * 工具真实返回摘要（仅 assistant 消息，模型专用，前端不渲染）：
     * 供下一轮构建 LLM 上下文时拼接到 assistant 消息文本尾部，
     * 让模型引用上轮真实数字而非重新编造。不进 text/segments，
     * 前端历史渲染只读 text/segments，用户不可见。
     */
    private String digest;

    public ChatHistoryContent() {
    }

    public ChatHistoryContent(String text) {
        this.text = text;
    }

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text;
    }

    public List<ToolCallRecord> getToolCalls() {
        return toolCalls;
    }

    public void setToolCalls(List<ToolCallRecord> toolCalls) {
        this.toolCalls = toolCalls;
    }

    public List<ContentSegment> getSegments() {
        return segments;
    }

    public void setSegments(List<ContentSegment> segments) {
        this.segments = segments;
    }

    public String getDigest() {
        return digest;
    }

    public void setDigest(String digest) {
        this.digest = digest;
    }
}
