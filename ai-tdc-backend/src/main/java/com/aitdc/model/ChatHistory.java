package com.aitdc.model;

import java.time.LocalDateTime;

/**
 * AI 对话历史记录实体，对应 ai_td_chat_history 表。
 *
 * <p>表结构对标 OpenAI/Anthropic 标准：
 * <ul>
 *   <li>每条消息一行（不是一轮一行）</li>
 *   <li>content 为 JSONB，存结构化数据（text + toolCalls）</li>
 *   <li>role 区分 user/assistant/system</li>
 * </ul>
 *
 * @author ai-tdc
 * @date 2026-07-06
 */
public class ChatHistory {

    private Long id;

    /** 会话ID */
    private String sessionId;

    /** 角色：user/assistant/system */
    private String role;

    /** 消息内容（JSONB 结构） */
    private ChatHistoryContent content;

    /** 用户ID（用于权限隔离与按用户查询） */
    private Integer userId;

    /** AI 模型名（仅 assistant 消息有） */
    private String model;

    /** token 消耗数（仅 assistant 消息有） */
    private Integer tokens;

    /** 工具调用记录 JSON 字符串（冗余字段，便于 SQL 直接查询；主数据在 content.toolCalls） */
    private String toolCalls;

    /** 扩展元数据 JSONB */
    private String metadata;

    private Integer isDeleted;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public ChatHistoryContent getContent() {
        return content;
    }

    public void setContent(ChatHistoryContent content) {
        this.content = content;
    }

    public Integer getUserId() {
        return userId;
    }

    public void setUserId(Integer userId) {
        this.userId = userId;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public Integer getTokens() {
        return tokens;
    }

    public void setTokens(Integer tokens) {
        this.tokens = tokens;
    }

    public String getToolCalls() {
        return toolCalls;
    }

    public void setToolCalls(String toolCalls) {
        this.toolCalls = toolCalls;
    }

    public String getMetadata() {
        return metadata;
    }

    public void setMetadata(String metadata) {
        this.metadata = metadata;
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
        return "ChatHistory{"
            + "id=" + id
            + ", sessionId='" + sessionId + '\''
            + ", role='" + role + '\''
            + ", createdAt=" + createdAt
            + '}';
    }
}
