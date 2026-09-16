package com.aitdc.model;

import java.time.LocalDateTime;

/**
 * 定时任务配置实体，对应 ai_td_scheduled_task 表。
 *
 * @author ai-tdc
 * @date 2026-09-04
 */
public class ScheduledTask {

    private Long id;
    private String name;
    private String taskType;
    private String cron;
    private String targetUrl;
    private Long targetDatasetId;
    /** 是否保存抓取数据：true 入库数据沙箱，false 仅飞书推送不落库 */
    private Boolean saveData;
    private String remark;
    private String status;
    private LocalDateTime lastRunAt;
    /** 归属用户ID；null 表示历史遗留任务（不归属任何个人）。 */
    private Integer userId;
    private String createdBy;
    private Integer isDeleted;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Integer getUserId() {
        return userId;
    }

    public void setUserId(Integer userId) {
        this.userId = userId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getTaskType() {
        return taskType;
    }

    public void setTaskType(String taskType) {
        this.taskType = taskType;
    }

    public String getCron() {
        return cron;
    }

    public void setCron(String cron) {
        this.cron = cron;
    }

    public String getTargetUrl() {
        return targetUrl;
    }

    public void setTargetUrl(String targetUrl) {
        this.targetUrl = targetUrl;
    }

    public Long getTargetDatasetId() {
        return targetDatasetId;
    }

    public void setTargetDatasetId(Long targetDatasetId) {
        this.targetDatasetId = targetDatasetId;
    }

    public Boolean getSaveData() {
        return saveData;
    }

    public void setSaveData(Boolean saveData) {
        this.saveData = saveData;
    }

    public String getRemark() {
        return remark;
    }

    public void setRemark(String remark) {
        this.remark = remark;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public LocalDateTime getLastRunAt() {
        return lastRunAt;
    }

    public void setLastRunAt(LocalDateTime lastRunAt) {
        this.lastRunAt = lastRunAt;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(String createdBy) {
        this.createdBy = createdBy;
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
        return "ScheduledTask{"
            + "id=" + id
            + ", name='" + name + '\''
            + ", taskType='" + taskType + '\''
            + ", cron='" + cron + '\''
            + ", status='" + status + '\''
            + '}';
    }
}