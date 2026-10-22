package com.aitdc.model;

import java.time.LocalDateTime;

/**
 * AI 建群记录（人工桥接咨询群），对应 ai_td_bridge_group 表。
 *
 * <p>建群成功时落一条记录，定时任务按创建时间推进生命周期：
 * 满 7 天发到期提醒（status=1）、满 10 天自动解散（status=2）。</p>
 *
 * @author ai-tdc
 * @date 2026-10-22
 */
public class BridgeGroup {

    /** 状态：存续 */
    public static final String STATUS_ACTIVE = "0";

    /** 状态：已发到期提醒 */
    public static final String STATUS_REMINDED = "1";

    /** 状态：已解散 */
    public static final String STATUS_DISSOLVED = "2";

    private Long id;

    /** 发起建群的会话 id */
    private String sessionId;

    /** 飞书群 chat_id */
    private String chatId;

    /** 群名称 */
    private String groupName;

    /** 悬浮球功能点 key（find-product/find-dev） */
    private String fabActionKey;

    /** 状态: 0=存续 1=已发到期提醒 2=已解散 */
    private String status;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }

    public String getChatId() {
        return chatId;
    }

    public void setChatId(String chatId) {
        this.chatId = chatId;
    }

    public String getGroupName() {
        return groupName;
    }

    public void setGroupName(String groupName) {
        this.groupName = groupName;
    }

    public String getFabActionKey() {
        return fabActionKey;
    }

    public void setFabActionKey(String fabActionKey) {
        this.fabActionKey = fabActionKey;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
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
        return "BridgeGroup{id=" + id + ", sessionId=" + sessionId + ", chatId=" + chatId
                + ", groupName=" + groupName + ", status=" + status + "}";
    }
}
