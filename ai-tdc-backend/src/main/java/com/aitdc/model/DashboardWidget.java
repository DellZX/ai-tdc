package com.aitdc.model;

import java.time.LocalDateTime;

/**
 * 看板卡片实体，映射 PG 表 ai_td_dashboard_widget。
 *
 * <p>卡片 = 数据定义 + 渲染配置 + 可交互过滤器。data_definition 用户不可手改，
 * 只能源自 AI 提案（propose_widget）链路，后端保存时执行全套安全校验。</p>
 *
 * <p>数据源类型：
 * <ul>
 *   <li>SQL：参数化只读 SELECT（ClickHouse），执行时注入过滤器值并包装分页/限行；</li>
 *   <li>API：{path, method, params} JSON，经 TdcApiClient 以数据执行身份转发。</li>
 * </ul></p>
 *
 * @author ai-tdc
 * @date 2026-10-26
 */
public class DashboardWidget {

    /** 数据源类型：ClickHouse SQL */
    public static final String SOURCE_SQL = "SQL";

    /** 数据源类型：center-data 业务接口 */
    public static final String SOURCE_API = "API";

    private Long id;

    private Long dashboardId;

    private String title;

    /** SQL / API */
    private String dataSourceType;

    /** SQL 型：参数化 SELECT；API 型：{path, method, params} JSON */
    private String dataDefinition;

    /** kpi / line / bar / table */
    private String chartType;

    /** ECharts 追加配置 JSON（轴名、单位等，前端合并渲染） */
    private String chartOptions;

    /** 可调参数声明 JSON：[{name,type,default,label}]，执行时注入 SQL 占位符 */
    private String filterSchema;

    /** 默认排序（SQL 型表格卡片必填，如 "play_count DESC"），保证翻页稳定 */
    private String defaultOrderBy;

    /** 网格位置 JSON：{x,y,w,h}，前端拖拽回存 */
    private String positionJson;

    /** 刷新间隔秒（0=手动刷新，一期仅手动） */
    private Integer refreshInterval;

    /** AI 提案 id（proposeWidget 产出，保存时回传落库，用于历史回放回查保存状态；手工加卡为空） */
    private String proposalId;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getDashboardId() { return dashboardId; }
    public void setDashboardId(Long dashboardId) { this.dashboardId = dashboardId; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getDataSourceType() { return dataSourceType; }
    public void setDataSourceType(String dataSourceType) { this.dataSourceType = dataSourceType; }

    public String getDataDefinition() { return dataDefinition; }
    public void setDataDefinition(String dataDefinition) { this.dataDefinition = dataDefinition; }

    public String getChartType() { return chartType; }
    public void setChartType(String chartType) { this.chartType = chartType; }

    public String getChartOptions() { return chartOptions; }
    public void setChartOptions(String chartOptions) { this.chartOptions = chartOptions; }

    public String getFilterSchema() { return filterSchema; }
    public void setFilterSchema(String filterSchema) { this.filterSchema = filterSchema; }

    public String getDefaultOrderBy() { return defaultOrderBy; }
    public void setDefaultOrderBy(String defaultOrderBy) { this.defaultOrderBy = defaultOrderBy; }

    public String getPositionJson() { return positionJson; }
    public void setPositionJson(String positionJson) { this.positionJson = positionJson; }

    public Integer getRefreshInterval() { return refreshInterval; }
    public void setRefreshInterval(Integer refreshInterval) { this.refreshInterval = refreshInterval; }

    public String getProposalId() { return proposalId; }
    public void setProposalId(String proposalId) { this.proposalId = proposalId; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }

    @Override
    public String toString() {
        return "DashboardWidget{id=" + id + ", dashboardId=" + dashboardId + ", title='" + title
                + "', dataSourceType=" + dataSourceType + ", chartType=" + chartType + "}";
    }
}
