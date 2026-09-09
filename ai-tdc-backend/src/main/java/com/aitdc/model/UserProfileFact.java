package com.aitdc.model;

import java.time.LocalDateTime;

/**
 * 用户画像事实实体，对应 ai_td_user_profile 表。
 *
 * <p>每条事实一行：fact_key 是简短键名（如"常用平台"），
 * fact_value 是一句话事实（如"主要看 QQ 音乐和网易云的数据"）。</p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
public class UserProfileFact {

    /** 事实类型：长期偏好 */
    public static final String TYPE_STABLE = "stable";
    /** 事实类型：近期关注 */
    public static final String TYPE_DYNAMIC = "dynamic";

    private Long id;
    private Integer userId;
    private String factType;
    private String factKey;
    private String factValue;
    private String source;
    private Integer useCount;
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

    public String getFactType() {
        return factType;
    }

    public void setFactType(String factType) {
        this.factType = factType;
    }

    public String getFactKey() {
        return factKey;
    }

    public void setFactKey(String factKey) {
        this.factKey = factKey;
    }

    public String getFactValue() {
        return factValue;
    }

    public void setFactValue(String factValue) {
        this.factValue = factValue;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public Integer getUseCount() {
        return useCount;
    }

    public void setUseCount(Integer useCount) {
        this.useCount = useCount;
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
        return "UserProfileFact{"
            + "id=" + id
            + ", userId=" + userId
            + ", factType='" + factType + '\''
            + ", factKey='" + factKey + '\''
            + ", source='" + source + '\''
            + ", updatedAt=" + updatedAt
            + '}';
    }
}
