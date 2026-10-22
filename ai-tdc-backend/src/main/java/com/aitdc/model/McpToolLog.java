package com.aitdc.model;

import java.time.LocalDateTime;

/**
 * MCP 工具调用日志实体，对应 ai_td_mcp_tool_log 表。
 *
 * @author ai-tdc
 * @date 2026-07-06
 */
public class McpToolLog {

    private Long id;
    private String toolName;
    private String inputParams;
    private String outputResult;
    private String status;
    private Long durationMs;
    private String caller;
    private String errorMsg;
    /** 所属会话ID（用于依据绑定：定位到具体 chat 会话） */
    private String sessionId;
    /** 所属轮次ID（用于依据绑定：定位到具体一轮对话，与 session_event/chat_history 关联） */
    private String turnId;
    /** 所属子 agent id（主 agent 调用为 null；用于主/子 agent 调用精确归因，2026-10-21 事故排查缺口） */
    private String agentId;
    private Integer isDeleted;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getToolName() {
        return toolName;
    }

    public void setToolName(String toolName) {
        this.toolName = toolName;
    }

    public String getInputParams() {
        return inputParams;
    }

    public void setInputParams(String inputParams) {
        this.inputParams = inputParams;
    }

    public String getOutputResult() {
        return outputResult;
    }

    public void setOutputResult(String outputResult) {
        this.outputResult = outputResult;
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

    public String getCaller() {
        return caller;
    }

    public void setCaller(String caller) {
        this.caller = caller;
    }

    public String getErrorMsg() {
        return errorMsg;
    }

    public void setErrorMsg(String errorMsg) {
        this.errorMsg = errorMsg;
    }

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }

    public String getTurnId() {
        return turnId;
    }

    public void setTurnId(String turnId) {
        this.turnId = turnId;
    }

    public String getAgentId() {
        return agentId;
    }

    public void setAgentId(String agentId) {
        this.agentId = agentId;
    }

    public Integer getIsDeleted() {
        return isDeleted;
    }

    public void setIsDeleted(Integer isDeleted) {
        this.isDeleted = isDeleted;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    @Override
    public String toString() {
        return "McpToolLog{"
            + "id=" + id
            + ", toolName='" + toolName + '\''
            + ", status='" + status + '\''
            + ", durationMs=" + durationMs
            + ", createdAt=" + createdAt
            + '}';
    }
}
