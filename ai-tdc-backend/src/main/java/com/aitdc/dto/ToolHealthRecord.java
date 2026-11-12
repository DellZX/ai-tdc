package com.aitdc.dto;

import java.time.LocalDateTime;

/**
 * 工具可用性探活结果（ai_td_tool_health 表传输对象）。
 *
 * <p>元数据回归探活每天抽样调用注册工具的真实接口（限 GET + 分页参数），
 * 把"接口不可用/必填上下文缺失/无权限"沉淀到本对象，
 * 供管理页排查"检索能命中但调用必失败"的僵尸工具。</p>
 *
 * @author ai-tdc
 * @date 2026-11-12
 */
public class ToolHealthRecord {

    /** 关联 backend_api.id */
    private Integer apiId;

    /** 运行时工具名（便于管理页直接对照检索结果） */
    private String toolName;

    /** 接口路径 */
    private String path;

    /** healthy / unavailable / no_permission / error / unknown */
    private String status;

    /** HTTP 状态码（异常时可能为空） */
    private Integer httpStatus;

    /** 失败摘要（截断 300 字符） */
    private String errorMsg;

    /** 耗时毫秒 */
    private Integer latencyMs;

    /** 连续失败次数（成功清零） */
    private Integer failCount;

    /** 最近探活时间 */
    private LocalDateTime checkedAt;

    public Integer getApiId() {
        return apiId;
    }

    public void setApiId(Integer apiId) {
        this.apiId = apiId;
    }

    public String getToolName() {
        return toolName;
    }

    public void setToolName(String toolName) {
        this.toolName = toolName;
    }

    public String getPath() {
        return path;
    }

    public void setPath(String path) {
        this.path = path;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Integer getHttpStatus() {
        return httpStatus;
    }

    public void setHttpStatus(Integer httpStatus) {
        this.httpStatus = httpStatus;
    }

    public String getErrorMsg() {
        return errorMsg;
    }

    public void setErrorMsg(String errorMsg) {
        this.errorMsg = errorMsg;
    }

    public Integer getLatencyMs() {
        return latencyMs;
    }

    public void setLatencyMs(Integer latencyMs) {
        this.latencyMs = latencyMs;
    }

    public Integer getFailCount() {
        return failCount;
    }

    public void setFailCount(Integer failCount) {
        this.failCount = failCount;
    }

    public LocalDateTime getCheckedAt() {
        return checkedAt;
    }

    public void setCheckedAt(LocalDateTime checkedAt) {
        this.checkedAt = checkedAt;
    }
}
