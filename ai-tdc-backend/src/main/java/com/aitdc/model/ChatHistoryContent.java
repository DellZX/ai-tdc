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
}
