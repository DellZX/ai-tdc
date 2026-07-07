package com.aitdc.model;

import java.time.LocalDateTime;

/**
 * AI 对话历史记录实体，对应 ai_td_chat_history 表。
 *
 * @author ai-tdc
 * @date 2026-07-06
 */
public class ChatHistory {

    private Long id;
    private String sessionId;
    private String role;
    private String content;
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

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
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
