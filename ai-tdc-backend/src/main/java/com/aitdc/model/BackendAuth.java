package com.aitdc.model;

import java.time.LocalDateTime;

/**
 * Backend auth entity, maps to backend_auth table. Links a menu or operation
 * (via item_id + type) as an authorizable item that can be assigned to users,
 * roles, and groups.
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
public class BackendAuth {

    private Integer id;
    private Integer itemId;
    private Integer type;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    /**
     * Auth type indicating whether the referenced item is a menu or an operation.
     */
    public enum Type {

        /** 菜单 */
        MENU(1),

        /** 操作 */
        OPERATION(2);

        private final int value;

        Type(int value) {
            this.value = value;
        }

        public int getValue() {
            return value;
        }
    }

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public Integer getItemId() {
        return itemId;
    }

    public void setItemId(Integer itemId) {
        this.itemId = itemId;
    }

    public Integer getType() {
        return type;
    }

    public void setType(Integer type) {
        this.type = type;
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
