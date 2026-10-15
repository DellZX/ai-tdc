package com.aitdc.model;

import java.time.LocalDateTime;

/**
 * ClickHouse 表授权记录，映射 ai_td_table_grant 表。
 *
 * <p>把某张表授权给一个部门（backend_group.id）或一个角色（backend_role.id），
 * 被授权对象即可查询该表（whitelisted 基线之外的增量开放）。grant_type 取
 * group / role，grant_id 为对应主键。</p>
 *
 * @author ai-tdc
 * @date 2026-10-15
 */
public class TableGrant {

    private Long id;
    private String databaseName;
    private String tableName;

    /** 授权对象类型：group=部门 / role=角色 */
    private String grantType;

    /** 授权对象主键：grant_type=group 时为 backend_group.id，role 时为 backend_role.id */
    private Integer grantId;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getDatabaseName() { return databaseName; }
    public void setDatabaseName(String databaseName) { this.databaseName = databaseName; }

    public String getTableName() { return tableName; }
    public void setTableName(String tableName) { this.tableName = tableName; }

    public String getGrantType() { return grantType; }
    public void setGrantType(String grantType) { this.grantType = grantType; }

    public Integer getGrantId() { return grantId; }
    public void setGrantId(Integer grantId) { this.grantId = grantId; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
