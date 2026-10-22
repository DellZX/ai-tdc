package com.aitdc.model;

import java.time.LocalDateTime;

/**
 * 需求单提交记录，对应 ai_td_requirement_record 表。
 *
 * <p>submit_requirement 工具写入的本地镜像（飞书多维表格是审批入口，
 * 本地表持有轮询锚点与通知目标）。一期只写；二期轮询审批状态后回写
 * status / reject_reason 并飞书通知提交人。</p>
 *
 * @author ai-tdc
 * @date 2026-10-21
 */
public class RequirementRecord {

    /** 状态：待审批（提交后初始态） */
    public static final String STATUS_PENDING = "PENDING";
    /** 状态：审批通过（二期回填，四期触发 coding agent 的挂载点） */
    public static final String STATUS_APPROVED = "APPROVED";
    /** 状态：审批驳回（二期回填 reject_reason 并通知用户） */
    public static final String STATUS_REJECTED = "REJECTED";

    private Long id;
    private String userEmail;
    private String conversationId;
    private Long fabActionId;
    private String category;
    private String title;
    private String content;
    private String feishuAppToken;
    private String feishuRecordId;
    private String status;
    private String rejectReason;
    private Integer isDeleted;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getUserEmail() {
        return userEmail;
    }

    public void setUserEmail(String userEmail) {
        this.userEmail = userEmail;
    }

    public String getConversationId() {
        return conversationId;
    }

    public void setConversationId(String conversationId) {
        this.conversationId = conversationId;
    }

    public Long getFabActionId() {
        return fabActionId;
    }

    public void setFabActionId(Long fabActionId) {
        this.fabActionId = fabActionId;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getFeishuAppToken() {
        return feishuAppToken;
    }

    public void setFeishuAppToken(String feishuAppToken) {
        this.feishuAppToken = feishuAppToken;
    }

    public String getFeishuRecordId() {
        return feishuRecordId;
    }

    public void setFeishuRecordId(String feishuRecordId) {
        this.feishuRecordId = feishuRecordId;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getRejectReason() {
        return rejectReason;
    }

    public void setRejectReason(String rejectReason) {
        this.rejectReason = rejectReason;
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
