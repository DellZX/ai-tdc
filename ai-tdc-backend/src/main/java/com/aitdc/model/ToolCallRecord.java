package com.aitdc.model;

/**
 * 工具调用记录（精简版，只保留前端展示与历史回放需要的字段）。
 *
 * <p>对应 OpenAI Chat Completion message.tool_calls 数组元素，但仅保留展示字段，
 * 完整调用日志走 ai_td_mcp_tool_log 表。
 *
 * @author ai-tdc
 * @date 2026-08-03
 */
public class ToolCallRecord {

    /** 工具名称（如 tdc_get_chart_detail） */
    private String name;

    /** 入参 JSON 字符串 */
    private String args;

    /** 返回结果 JSON 字符串（可能截断） */
    private String result;

    /** 调用状态：running/success/error */
    private String status;

    /** 工具执行耗时（毫秒） */
    private Long durationMs;

    public ToolCallRecord() {
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getArgs() {
        return args;
    }

    public void setArgs(String args) {
        this.args = args;
    }

    public String getResult() {
        return result;
    }

    public void setResult(String result) {
        this.result = result;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Long getDurationMs() {
        return durationMs;
    }

    public void setDurationMs(Long durationMs) {
        this.durationMs = durationMs;
    }
}
