package com.aitdc.model;

import java.time.LocalDateTime;

/**
 * 页面关联接口映射实体，对应 ai_td_page_api_rel 表。
 *
 * <p>一条记录 = 某前端路由关联一个注册中心接口（path + http_method）。
 * 会话准备阶段按当前路由解析出接口集合，过滤用户权限后直挂为高优工具。</p>
 *
 * @author ai-tdc
 * @date 2026-10-22
 */
public class PageApiRel {

    private Long id;
    /** 前端路由路径（如 /music/dashi/infringement-monitor） */
    private String pageRoute;
    /** 注册中心接口路径（ai_td_tool_registry.path） */
    private String apiPath;
    /** HTTP 方法（GET/POST/...，同 path 多方法各一行） */
    private String httpMethod;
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

    public String getApiPath() {
        return apiPath;
    }

    public void setApiPath(String apiPath) {
        this.apiPath = apiPath;
    }

    public String getHttpMethod() {
        return httpMethod;
    }

    public void setHttpMethod(String httpMethod) {
        this.httpMethod = httpMethod;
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
        return "PageApiRel{"
            + "id=" + id
            + ", pageRoute=" + pageRoute
            + ", apiPath=" + apiPath
            + ", httpMethod=" + httpMethod
            + '}';
    }
}
