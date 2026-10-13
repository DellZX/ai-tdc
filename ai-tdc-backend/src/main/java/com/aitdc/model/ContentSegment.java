package com.aitdc.model;

import java.util.List;

/**
 * 消息内容时间线段落，对应 ai_td_chat_history.content.segments 数组元素（JSONB 内层结构）。
 *
 * <p>把一轮回复按发生顺序切成三类段落，前端按数组顺序交错渲染
 * （工具/子agent卡片出现在其真正被调用的正文位置），保证实时流式与历史回放展示一致：
 * <ul>
 *   <li>text：文本段落（text 为该段正文）</li>
 *   <li>tools：主 agent 工具调用段落（toolCalls 为相邻无正文间隔的一组调用）</li>
 *   <li>agents：子 agent 卡片段落（subagents 为卡片组，含各自工具链）</li>
 * </ul>
 *
 * <p>三个内容字段按 type 二选一，由 {@link TurnTimelineBuilder}（服务层）负责组装。
 * 该字段纯为前端展示服务；LLM 上下文构建仍以 text/toolCalls 为准，互不影响。
 *
 * @author ai-tdc
 * @date 2026-10-12
 */
public class ContentSegment {

    /** 段落类型：text/tools/agents */
    private String type;

    /** 文本段落内容（type=text 时有效） */
    private String text;

    /** 主 agent 工具调用记录（type=tools 时有效） */
    private List<ToolCallRecord> toolCalls;

    /** 子 agent 卡片组（type=agents 时有效） */
    private List<SubagentRecord> subagents;

    public ContentSegment() {
    }

    public ContentSegment(String type) {
        this.type = type;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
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

    public List<SubagentRecord> getSubagents() {
        return subagents;
    }

    public void setSubagents(List<SubagentRecord> subagents) {
        this.subagents = subagents;
    }
}
