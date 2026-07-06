package com.aitdc.model;

import java.time.LocalDateTime;

/**
 * Backend API entity, maps to backend_api table. Represents a registered
 * request pattern (URL + HTTP method) that can be linked to operations.
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
public class BackendApi {

    private Integer id;
    private String pattern;
    private Integer httpMethodId;
    private String description;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public String getPattern() {
        return pattern;
    }

    public void setPattern(String pattern) {
        this.pattern = pattern;
    }

    public Integer getHttpMethodId() {
        return httpMethodId;
    }

    public void setHttpMethodId(Integer httpMethodId) {
        this.httpMethodId = httpMethodId;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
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
