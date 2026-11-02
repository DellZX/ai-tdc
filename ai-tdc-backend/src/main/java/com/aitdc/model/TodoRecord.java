package com.aitdc.model;

/**
 * 任务清单条目（前端展示/时间线段落/SSE 推送的轻量载荷）。
 *
 * <p>与 {@link ChatTodo}（数据库实体）解耦：推送与落库 segments 只需要
 * content/status 两个展示字段，不携带表结构与归属信息。</p>
 *
 * @author ai-tdc
 * @date 2026-10-30
 */
public class TodoRecord {

    /** 任务内容 */
    private String content;

    /** 状态：pending待办/in_progress进行中/completed已完成 */
    private String status;

    public TodoRecord() {
    }

    public TodoRecord(String content, String status) {
        this.content = content;
        this.status = status;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }
}
