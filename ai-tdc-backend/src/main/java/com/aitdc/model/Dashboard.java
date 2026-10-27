package com.aitdc.model;

import java.time.LocalDateTime;

/**
 * 自定义看板实体，映射 PG 表 ai_td_dashboard。
 *
 * <p>业务用户通过 AI 对话搭建的自助看板，配置与数据分离：本表只存
 * "怎么取数 + 怎么画"（layout_json + 关联 widget），数据每次打开时实时执行。</p>
 *
 * @author ai-tdc
 * @date 2026-10-26
 */
public class Dashboard {

    /** 看板状态：正常 */
    public static final int STATUS_ACTIVE = 1;

    /** 看板状态：已删除（逻辑删除） */
    public static final int STATUS_DELETED = 0;

    private Long id;

    /** 创建者 backend_user.id（数据执行身份：分享场景按此人的表权限/接口权限取数） */
    private Long ownerUserId;

    private String name;

    private String description;

    /** 全局布局 JSON（卡片网格位置快照，前端拖拽后回存） */
    private String layoutJson;

    /** 1=正常 0=已删除 */
    private Integer status;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getOwnerUserId() { return ownerUserId; }
    public void setOwnerUserId(Long ownerUserId) { this.ownerUserId = ownerUserId; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getLayoutJson() { return layoutJson; }
    public void setLayoutJson(String layoutJson) { this.layoutJson = layoutJson; }

    public Integer getStatus() { return status; }
    public void setStatus(Integer status) { this.status = status; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }

    @Override
    public String toString() {
        return "Dashboard{id=" + id + ", ownerUserId=" + ownerUserId + ", name='" + name
                + "', status=" + status + ", createdAt=" + createdAt + "}";
    }
}
