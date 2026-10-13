package com.aitdc.model;

import java.util.List;

/**
 * 子 agent 运行记录，对应 content.segments 中 agents 段落的卡片元素（JSONB 内层结构）。
 *
 * <p>补齐此前未落库的子 agent 信息：此前 agent 生命周期事件只进 SSE 不落库，
 * 历史回放丢失子 agent 卡片。字段与前端 SubagentInfo 展示模型一一对应。
 *
 * @author ai-tdc
 * @date 2026-10-12
 */
public class SubagentRecord {

    /** 子 agent id（agent: 事件中的 agent_id，卡片唯一标识） */
    private String agentId;

    /** 子 agent 名称（卡片标题） */
    private String agentName;

    /** 子任务目标描述（start 事件携带） */
    private String objective;

    /** 运行状态：running/success/error/stopped */
    private String status;

    /** 结果摘要（finish 事件携带） */
    private String summary;

    /** 该子 agent 自己的工具调用链（与主 agent 的工具调用分开渲染） */
    private List<ToolCallRecord> toolCalls;

    public SubagentRecord() {
    }

    public String getAgentId() {
        return agentId;
    }

    public void setAgentId(String agentId) {
        this.agentId = agentId;
    }

    public String getAgentName() {
        return agentName;
    }

    public void setAgentName(String agentName) {
        this.agentName = agentName;
    }

    public String getObjective() {
        return objective;
    }

    public void setObjective(String objective) {
        this.objective = objective;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public List<ToolCallRecord> getToolCalls() {
        return toolCalls;
    }

    public void setToolCalls(List<ToolCallRecord> toolCalls) {
        this.toolCalls = toolCalls;
    }
}
