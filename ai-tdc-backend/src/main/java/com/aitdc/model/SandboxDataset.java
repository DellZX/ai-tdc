package com.aitdc.model;

import java.time.LocalDateTime;

/**
 * 数据沙箱数据集实体，对应 ai_td_sandbox_dataset 表。
 *
 * @author ai-tdc
 * @date 2026-09-04
 */
public class SandboxDataset {

    private Long id;
    private String name;
    private String sourceUrl;
    private String remark;
    private String creator;
    private Integer isDeleted;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getSourceUrl() {
        return sourceUrl;
    }

    public void setSourceUrl(String sourceUrl) {
        this.sourceUrl = sourceUrl;
    }

    public String getRemark() {
        return remark;
    }

    public void setRemark(String remark) {
        this.remark = remark;
    }

    public String getCreator() {
        return creator;
    }

    public void setCreator(String creator) {
        this.creator = creator;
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
        return "SandboxDataset{"
            + "id=" + id
            + ", name='" + name + '\''
            + ", sourceUrl='" + sourceUrl + '\''
            + ", createdAt=" + createdAt
            + '}';
    }
}