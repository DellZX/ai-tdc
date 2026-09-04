package com.aitdc.model;

import java.time.LocalDateTime;

/**
 * 数据沙箱数据行实体，对应 ai_td_sandbox_record 表。
 *
 * @author ai-tdc
 * @date 2026-09-04
 */
public class SandboxRecord {

    private Long id;
    private Long datasetId;
    private String contentJson;
    private LocalDateTime createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getDatasetId() {
        return datasetId;
    }

    public void setDatasetId(Long datasetId) {
        this.datasetId = datasetId;
    }

    public String getContentJson() {
        return contentJson;
    }

    public void setContentJson(String contentJson) {
        this.contentJson = contentJson;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    @Override
    public String toString() {
        return "SandboxRecord{"
            + "id=" + id
            + ", datasetId=" + datasetId
            + ", contentJson='" + contentJson + '\''
            + ", createdAt=" + createdAt
            + '}';
    }
}