package com.aitdc.model;

import java.time.LocalDateTime;

/**
 * RAG 知识库实体，对应 ai_td_kb 表。
 *
 * @author ai-tdc
 * @date 2026-07-19
 */
public class Kb {

    private Long id;
    private String name;
    private String description;
    private String scope;
    private Integer ownerId;
    private String icon;
    private Integer isSeed;
    private Integer isDeleted;
    /** 部门挂载节点(backend_group.id)，scope=department 时生效 */
    private Long deptGroupId;
    /** 库类型：normal 正常 / example 示例（不参与 AI 检索） */
    private String kbType;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getScope() { return scope; }
    public void setScope(String scope) { this.scope = scope; }
    public Integer getOwnerId() { return ownerId; }
    public void setOwnerId(Integer ownerId) { this.ownerId = ownerId; }
    public String getIcon() { return icon; }
    public void setIcon(String icon) { this.icon = icon; }
    public Integer getIsSeed() { return isSeed; }
    public void setIsSeed(Integer isSeed) { this.isSeed = isSeed; }
    public Integer getIsDeleted() { return isDeleted; }
    public void setIsDeleted(Integer isDeleted) { this.isDeleted = isDeleted; }
    public Long getDeptGroupId() { return deptGroupId; }
    public void setDeptGroupId(Long deptGroupId) { this.deptGroupId = deptGroupId; }
    public String getKbType() { return kbType; }
    public void setKbType(String kbType) { this.kbType = kbType; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
