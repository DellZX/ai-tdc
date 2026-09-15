package com.aitdc.model;

import java.time.LocalDateTime;

/**
 * 页面上下文字典实体，对应 ai_td_page_context 表。
 *
 * <p>悬浮球发送消息时携带当前路由，后端查本表把"当前页面说明 + 数据口径提示"
 * 注入 system prompt，让 AI 基于页面上下文精准作答。</p>
 *
 * @author ai-tdc
 * @date 2026-09-15
 */
public class PageContext {

    private Long id;
    /** 前端路由路径（如 /track/copyright-kpi/center-kpi） */
    private String pageRoute;
    /** 页面名称 */
    private String pageName;
    /** 页面功能说明（注入 system prompt 的主体） */
    private String pageDesc;
    /** 数据口径提示：该页面数据来源表/平台/指标口径等 */
    private String dataHint;
    /** 逻辑删除：0正常/1已删除 */
    private Integer isDeleted;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getPageRoute() {
        return pageRoute;
    }

    public void setPageRoute(String pageRoute) {
        this.pageRoute = pageRoute;
    }

    public String getPageName() {
        return pageName;
    }

    public void setPageName(String pageName) {
        this.pageName = pageName;
    }

    public String getPageDesc() {
        return pageDesc;
    }

    public void setPageDesc(String pageDesc) {
        this.pageDesc = pageDesc;
    }

    public String getDataHint() {
        return dataHint;
    }

    public void setDataHint(String dataHint) {
        this.dataHint = dataHint;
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

    @Override
    public String toString() {
        return "PageContext{"
            + "id=" + id
            + ", pageRoute=" + pageRoute
            + ", pageName=" + pageName
            + '}';
    }
}
