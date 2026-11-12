package com.aitdc.model;

import java.time.LocalDateTime;

/**
 * 对话首页运营位建议词配置，对应 ai_td_suggestion 表。
 *
 * <p>admin 可动态增删改；is_pinned + pinned_until 控制置顶
 * （pinned_until 为 NULL 表示永久置顶，非 NULL 到期自动回落普通排序）；
 * 个性化建议词由 LLM 生成、仅存 Redis，不落本表。</p>
 *
 * @author ai-tdc
 * @date 2026-10-27
 */
public class Suggestion {

    private Long id;
    /** 建议词文本（用户口吻一句话） */
    private String content;
    /** 绑定的真实能力（API pattern 或工具名），防引导幻觉 */
    private String capabilityRef;
    /** 来源：ops=管理端指定 / ai=定时任务生成 */
    private String source;
    /** 归属用户：NULL=全局词（过渡期所有用户可见），>0=该用户专属池 */
    private Long userId;
    /** 置顶：1置顶/0普通 */
    private Integer isPinned;
    /** 置顶到期时间，NULL=永久置顶 */
    private LocalDateTime pinnedUntil;
    /** 启用：1启用/0停用 */
    private Integer enabled;
    /** 排序，小的靠前 */
    private Integer sortOrder;
    /** 逻辑删除：0未删除/1已删除 */
    private Integer isDeleted;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getCapabilityRef() {
        return capabilityRef;
    }

    public void setCapabilityRef(String capabilityRef) {
        this.capabilityRef = capabilityRef;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public Integer getIsPinned() {
        return isPinned;
    }

    public void setIsPinned(Integer isPinned) {
        this.isPinned = isPinned;
    }

    public LocalDateTime getPinnedUntil() {
        return pinnedUntil;
    }

    public void setPinnedUntil(LocalDateTime pinnedUntil) {
        this.pinnedUntil = pinnedUntil;
    }

    public Integer getEnabled() {
        return enabled;
    }

    public void setEnabled(Integer enabled) {
        this.enabled = enabled;
    }

    public Integer getSortOrder() {
        return sortOrder;
    }

    public void setSortOrder(Integer sortOrder) {
        this.sortOrder = sortOrder;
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
