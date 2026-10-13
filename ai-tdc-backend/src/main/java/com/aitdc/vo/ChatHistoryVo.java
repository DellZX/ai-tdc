package com.aitdc.vo;

import java.time.LocalDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import com.aitdc.model.ChatHistory;
import com.aitdc.model.ChatHistoryContent;
import com.aitdc.model.ContentSegment;
import com.aitdc.model.ToolCallRecord;

/**
 * 对话历史 VO（供前端展示）。
 *
 * <p>响应字段全部使用 snake_case，由 Jackson 全局 snake_case 序列化配置处理。
 *
 * @author ai-tdc
 * @date 2026-08-03
 */
public class ChatHistoryVo {

    /** 消息ID */
    private Long id;

    /** 会话ID */
    private String sessionId;

    /** 角色：user/assistant/system */
    private String role;

    /** 消息文本（从 content.text 提取，前端直接展示用） */
    private String content;

    /** 工具调用记录（从 content.toolCalls 提取） */
    private List<ToolCallRecord> toolCalls;

    /** 内容时间线段落（从 content.segments 提取；老数据无该字段返回 null，前端走旧渲染） */
    private List<ContentSegment> segments;

    /** AI 模型名 */
    private String model;

    /** token 消耗 */
    private Integer tokens;

    /** 创建时间（会话列表场景下为该会话最近一条消息时间，即活跃时间） */
    private LocalDateTime createdAt;

    /** 是否有未读内容（仅会话分页列表接口填充；历史消息接口不返回该字段） */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean unread;

    public ChatHistoryVo() {
    }

    /** 从 ChatHistory 实体构造 VO（提取 content 内层字段到顶层） */
    public static ChatHistoryVo from(ChatHistory history) {
        ChatHistoryVo vo = new ChatHistoryVo();
        vo.id = history.getId();
        vo.sessionId = history.getSessionId();
        vo.role = history.getRole();
        vo.model = history.getModel();
        vo.tokens = history.getTokens();
        vo.createdAt = history.getCreatedAt();

        ChatHistoryContent content = history.getContent();
        if (content != null) {
            vo.content = content.getText();
            vo.toolCalls = content.getToolCalls();
            vo.segments = content.getSegments();
        }
        return vo;
    }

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

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public List<ToolCallRecord> getToolCalls() {
        return toolCalls;
    }

    public void setToolCalls(List<ToolCallRecord> toolCalls) {
        this.toolCalls = toolCalls;
    }

    public List<ContentSegment> getSegments() {
        return segments;
    }

    public void setSegments(List<ContentSegment> segments) {
        this.segments = segments;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public Integer getTokens() {
        return tokens;
    }

    public void setTokens(Integer tokens) {
        this.tokens = tokens;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public Boolean getUnread() {
        return unread;
    }

    public void setUnread(Boolean unread) {
        this.unread = unread;
    }
}
