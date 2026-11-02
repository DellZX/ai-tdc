package com.aitdc.model;

import java.time.LocalDateTime;

/**
 * AI 对话任务清单条目（对应 ai_td_chat_todo 表，单会话单清单、工具全量覆写）。
 *
 * @author ai-tdc
 * @date 2026-10-30
 */
public class ChatTodo {

    /** 主键 ID */
    private Long id;

    /** 会话 ID */
    private String sessionId;

    /** 归属用户 ID */
    private Long userId;

    /** 任务内容 */
    private String content;

    /** 状态：pending待办/in_progress进行中/completed已完成 */
    private String status;

    /** 排序序号（同会话内展示顺序） */
    private Integer sortNo;

    /** 逻辑删除：0未删除/1已删除 */
    private Integer isDeleted;

    /** 创建时间 */
    private LocalDateTime createdAt;

    /** 更新时间 */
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

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Integer getSortNo() {
        return sortNo;
    }

    public void setSortNo(Integer sortNo) {
        this.sortNo = sortNo;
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
}
