package com.aitdc.model;

import java.time.LocalDateTime;

/**
 * 悬浮球环形功能点配置，对应 ai_td_fab_action 表。
 *
 * <p>悬浮球点击后环形展开的功能小圆点，admin 可动态增删改；
 * action_type 决定点击行为，action_config 按类型存不同 JSON：</p>
 * <ul>
 *   <li>ai_session：{"preset":"requirement-mining","openingMessage":"开场白"}</li>
 *   <li>human_bridge：{"targetUserIds":["ou_xxx"],"groupNameTemplate":"..."}（三期）</li>
 *   <li>link：{"url":"https://..."}</li>
 * </ul>
 *
 * @author ai-tdc
 * @date 2026-10-21
 */
public class FabAction {

    /** 动作类型：AI 会话（进入指定预设的澄清会话） */
    public static final String TYPE_AI_SESSION = "ai_session";
    /** 动作类型：拉群找人（三期） */
    public static final String TYPE_HUMAN_BRIDGE = "human_bridge";
    /** 动作类型：外链跳转 */
    public static final String TYPE_LINK = "link";

    private Long id;
    private String actionKey;
    private String name;
    private String icon;
    private String color;
    private String actionType;
    private String actionConfig;
    private Integer sortOrder;
    private Integer enabled;
    private Integer isDeleted;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getActionKey() {
        return actionKey;
    }

    public void setActionKey(String actionKey) {
        this.actionKey = actionKey;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getIcon() {
        return icon;
    }

    public void setIcon(String icon) {
        this.icon = icon;
    }

    public String getColor() {
        return color;
    }

    public void setColor(String color) {
        this.color = color;
    }

    public String getActionType() {
        return actionType;
    }

    public void setActionType(String actionType) {
        this.actionType = actionType;
    }

    public String getActionConfig() {
        return actionConfig;
    }

    public void setActionConfig(String actionConfig) {
        this.actionConfig = actionConfig;
    }

    public Integer getSortOrder() {
        return sortOrder;
    }

    public void setSortOrder(Integer sortOrder) {
        this.sortOrder = sortOrder;
    }

    public Integer getEnabled() {
        return enabled;
    }

    public void setEnabled(Integer enabled) {
        this.enabled = enabled;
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
