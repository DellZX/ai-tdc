package com.aitdc.vo;

import java.time.LocalDateTime;

import com.aitdc.model.ScheduledTask;

/**
 * 定时任务 VO（供前端"定时任务"管理页展示）。
 *
 * <p>响应字段由 Jackson 全局 snake_case 序列化配置转为下划线输出。
 *
 * @author ai-tdc
 * @date 2026-09-04
 */
public class ScheduledTaskVo {

    /** 任务ID */
    private Long id;

    /** 任务名称 */
    private String name;

    /** 任务类型：crawl_save（抓取入库）等 */
    private String taskType;

    /** cron 表达式 */
    private String cron;

    /** 目标抓取 URL */
    private String targetUrl;

    /** 入库目标数据集ID（可空） */
    private Long targetDatasetId;

    /** 是否保存抓取数据：true 入库数据沙箱，false 仅飞书推送不落库 */
    private Boolean saveData;

    /** 备注 */
    private String remark;

    /** 状态：enabled/disabled */
    private String status;

    /** 最近执行时间 */
    private LocalDateTime lastRunAt;

    /** 创建时间 */
    private LocalDateTime createdAt;

    public ScheduledTaskVo() {
    }

    /** 从实体构造 VO */
    public static ScheduledTaskVo from(ScheduledTask task) {
        ScheduledTaskVo vo = new ScheduledTaskVo();
        vo.id = task.getId();
        vo.name = task.getName();
        vo.taskType = task.getTaskType();
        vo.cron = task.getCron();
        vo.targetUrl = task.getTargetUrl();
        vo.targetDatasetId = task.getTargetDatasetId();
        vo.saveData = task.getSaveData();
        vo.remark = task.getRemark();
        vo.status = task.getStatus();
        vo.lastRunAt = task.getLastRunAt();
        vo.createdAt = task.getCreatedAt();
        return vo;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getTaskType() {
        return taskType;
    }

    public void setTaskType(String taskType) {
        this.taskType = taskType;
    }

    public String getCron() {
        return cron;
    }

    public void setCron(String cron) {
        this.cron = cron;
    }

    public String getTargetUrl() {
        return targetUrl;
    }

    public void setTargetUrl(String targetUrl) {
        this.targetUrl = targetUrl;
    }

    public Long getTargetDatasetId() {
        return targetDatasetId;
    }

    public void setTargetDatasetId(Long targetDatasetId) {
        this.targetDatasetId = targetDatasetId;
    }

    public Boolean getSaveData() {
        return saveData;
    }

    public void setSaveData(Boolean saveData) {
        this.saveData = saveData;
    }

    public String getRemark() {
        return remark;
    }

    public void setRemark(String remark) {
        this.remark = remark;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public LocalDateTime getLastRunAt() {
        return lastRunAt;
    }

    public void setLastRunAt(LocalDateTime lastRunAt) {
        this.lastRunAt = lastRunAt;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}