package com.aitdc.model;

import java.time.LocalDateTime;

/**
 * Agent 经验规则实体，对应 ai_td_agent_memory 表。
 *
 * <p>每日自省把"发现的问题 + 处置方式"提炼为经验规则草稿，
 * 人工采纳（draft→active）后注入对话 system prompt 形成闭环。</p>
 *
 * @author ai-tdc
 * @date 2026-09-15
 */
public class AgentMemory {

    /** 状态：自省草稿待审核 */
    public static final String STATUS_DRAFT = "draft";
    /** 状态：已采纳生效（注入 system prompt） */
    public static final String STATUS_ACTIVE = "active";
    /** 状态：已废弃（不注入） */
    public static final String STATUS_ARCHIVED = "archived";

    private Long id;
    /** 规则标题（一句话概括） */
    private String title;
    /** 规则内容（遇到什么情况按什么方式处理） */
    private String content;
    /** 触发条件：什么情况下直接按该规则执行 */
    private String triggerDesc;
    /** 状态：draft/active/archived */
    private String status;
    /** 来源自省报告 id（手动创建为空） */
    private Long sourceReportId;
    /** 对话证据素材（JSON 数组，自省时引用的对话片段，供周度聚合升级为 Skill 使用） */
    private String materials;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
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

    public String getTriggerDesc() {
        return triggerDesc;
    }

    public void setTriggerDesc(String triggerDesc) {
        this.triggerDesc = triggerDesc;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Long getSourceReportId() {
        return sourceReportId;
    }

    public void setSourceReportId(Long sourceReportId) {
        this.sourceReportId = sourceReportId;
    }

    public String getMaterials() {
        return materials;
    }

    public void setMaterials(String materials) {
        this.materials = materials;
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
        return "AgentMemory{"
            + "id=" + id
            + ", title=" + title
            + ", status=" + status
            + '}';
    }
}
