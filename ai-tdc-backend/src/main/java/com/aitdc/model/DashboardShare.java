package com.aitdc.model;

import java.time.LocalDateTime;

/**
 * 看板分享实体，映射 PG 表 ai_td_dashboard_share。
 *
 * <p>分享语义：创建者身份 + 显式指定接收人。看板数据一律按创建者权限执行，
 * 接收人必须登录；不支持匿名链接。分享动作全量审计（granted_by + created_at）。</p>
 *
 * @author ai-tdc
 * @date 2026-10-26
 */
public class DashboardShare {

    /** 接收对象类型：单个用户 */
    public static final String TARGET_USER = "user";

    /** 接收对象类型：部门（部门内成员均可见） */
    public static final String TARGET_GROUP = "group";

    private Long id;

    private Long dashboardId;

    /** user / group */
    private String targetType;

    /** target_type=user 时为 backend_user.id；group 时为 backend_group.id */
    private Long targetId;

    /** 分享操作人 backend_user.id（审计用） */
    private Long grantedBy;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getDashboardId() { return dashboardId; }
    public void setDashboardId(Long dashboardId) { this.dashboardId = dashboardId; }

    public String getTargetType() { return targetType; }
    public void setTargetType(String targetType) { this.targetType = targetType; }

    public Long getTargetId() { return targetId; }
    public void setTargetId(Long targetId) { this.targetId = targetId; }

    public Long getGrantedBy() { return grantedBy; }
    public void setGrantedBy(Long grantedBy) { this.grantedBy = grantedBy; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }

    @Override
    public String toString() {
        return "DashboardShare{id=" + id + ", dashboardId=" + dashboardId
                + ", targetType=" + targetType + ", targetId=" + targetId
                + ", grantedBy=" + grantedBy + "}";
    }
}
