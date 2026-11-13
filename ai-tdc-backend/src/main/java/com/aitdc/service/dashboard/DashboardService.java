package com.aitdc.service.dashboard;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.aitdc.dto.DashboardListItem;
import com.aitdc.dto.DashboardSaveRequest;
import com.aitdc.dto.DashboardWidgetSaveRequest;
import com.aitdc.mapper.DashboardMapper;
import com.aitdc.mapper.DashboardShareMapper;
import com.aitdc.mapper.DashboardWidgetMapper;
import com.aitdc.mcp.tool.DbQueryTools;
import com.aitdc.model.Dashboard;
import com.aitdc.model.DashboardShare;
import com.aitdc.model.DashboardWidget;
import com.aitdc.service.permission.DeptGroupService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 自定义看板服务：看板/卡片 CRUD 编排 + 卡片保存校验 + 访问鉴权。
 *
 * <p>权限语义：看板是配置不是权限快照——SQL 型卡片保存时按 owner 表权限校验，
 * 数据执行时按数据执行身份实时校验（分享场景 = 创建者身份，见设计方案 3.3）。</p>
 *
 * <p>卡片保存校验（安全关键，见设计方案 5.3）：
 * <ol>
 *   <li>结构校验：图表类型/数据源类型枚举（Controller Bean Validation 已拦），
 *       SQL 型禁止自带 LIMIT（执行层统一包装分页/限行）；</li>
 *   <li>SQL 型图表类（line/bar）必须 GROUP BY（多条数据点），kpi 允许单值聚合，
 *       table 类必须提供默认排序（翻页稳定）；</li>
 *   <li>SQL 安全校验：复用 {@link DbQueryTools#validateWidgetSql} 全套守卫
 *       （单条 SELECT/黑名单/库白名单/表可见性/长度）；</li>
 *   <li>API 型：dataDefinition 必须是含 path/method 的合法 JSON；接口权限在
 *       执行时按转发身份实时校验（转发失败卡片显示错误，不固化权限快照）；</li>
 *   <li>filterSchema 必须是合法 JSON 数组（执行时参数注入走白名单校验）。</li>
 * </ol></p>
 *
 * @author ai-tdc
 * @date 2026-10-26
 */
@Service
public class DashboardService {

    private static final Logger log = LoggerFactory.getLogger(DashboardService.class);

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    /** SQL 数据定义中禁止出现 LIMIT（分页/限行由执行层统一包装，避免翻页与自带 LIMIT 打架） */
    private static final Pattern HAS_LIMIT = Pattern.compile("\\bLIMIT\\b", Pattern.CASE_INSENSITIVE);

    /** line/bar 图表必须聚合出多条数据点 */
    private static final Pattern HAS_GROUP_BY = Pattern.compile("\\bGROUP\\s+BY\\b", Pattern.CASE_INSENSITIVE);

    /** 默认排序格式：列名(可含点/反引号包裹中文别名) + 方向，支持多列逗号分隔，如 "play_count DESC, id ASC"、"v.sel_week DESC"、"`日变化量` DESC" */
    private static final Pattern ORDER_BY_FORMAT =
            Pattern.compile("^`?[a-zA-Z_\\u4e00-\\u9fa5][a-zA-Z0-9_.\\u4e00-\\u9fa5]*`?"
                    + "(\\s+(ASC|DESC))?(\\s*,\\s*`?[a-zA-Z_\\u4e00-\\u9fa5][a-zA-Z0-9_.\\u4e00-\\u9fa5]*`?"
                    + "(\\s+(ASC|DESC))?)*$", Pattern.CASE_INSENSITIVE);

    private final DashboardMapper dashboardMapper;
    private final DashboardWidgetMapper widgetMapper;
    private final DashboardShareMapper shareMapper;
    private final DbQueryTools dbQueryTools;
    private final DeptGroupService deptGroupService;
    private final JdbcTemplate jdbcTemplate;

    public DashboardService(DashboardMapper dashboardMapper,
                            DashboardWidgetMapper widgetMapper,
                            DashboardShareMapper shareMapper,
                            DbQueryTools dbQueryTools,
                            DeptGroupService deptGroupService,
                            @org.springframework.beans.factory.annotation.Qualifier("aiTdcDataSource")
                            javax.sql.DataSource dataSource) {
        this.dashboardMapper = dashboardMapper;
        this.widgetMapper = widgetMapper;
        this.shareMapper = shareMapper;
        this.dbQueryTools = dbQueryTools;
        this.deptGroupService = deptGroupService;
        this.jdbcTemplate = new JdbcTemplate(dataSource);
    }

    /** 启动时幂等建表（对齐 TableMetaStore 模式，PG 自动迁移无需手工 DDL） */
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        try {
            jdbcTemplate.execute(
                "CREATE TABLE IF NOT EXISTS ai_td_dashboard (\n"
                    + "    id            BIGSERIAL PRIMARY KEY,\n"
                    + "    owner_user_id BIGINT        NOT NULL,\n"
                    + "    name          VARCHAR(100)  NOT NULL,\n"
                    + "    description   VARCHAR(500)  DEFAULT '',\n"
                    + "    layout_json   TEXT          DEFAULT '',\n"
                    + "    status        SMALLINT      NOT NULL DEFAULT 1,\n"
                    + "    created_at    TIMESTAMP     DEFAULT CURRENT_TIMESTAMP,\n"
                    + "    updated_at    TIMESTAMP     DEFAULT CURRENT_TIMESTAMP\n"
                    + ")");
            jdbcTemplate.execute(
                "CREATE INDEX IF NOT EXISTS idx_dashboard_owner ON ai_td_dashboard (owner_user_id, status)");
            jdbcTemplate.execute(
                "CREATE TABLE IF NOT EXISTS ai_td_dashboard_widget (\n"
                    + "    id               BIGSERIAL PRIMARY KEY,\n"
                    + "    dashboard_id     BIGINT       NOT NULL,\n"
                    + "    title            VARCHAR(100) NOT NULL,\n"
                    + "    data_source_type VARCHAR(10)  NOT NULL,\n"
                    + "    data_definition  TEXT         NOT NULL,\n"
                    + "    chart_type       VARCHAR(20)  NOT NULL,\n"
                    + "    chart_options    TEXT         DEFAULT '',\n"
                    + "    filter_schema    TEXT         DEFAULT '',\n"
                    + "    default_order_by VARCHAR(200) DEFAULT '',\n"
                    + "    position_json    TEXT         DEFAULT '',\n"
                    + "    refresh_interval INT          NOT NULL DEFAULT 0,\n"
                    + "    created_at       TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,\n"
                    + "    updated_at       TIMESTAMP    DEFAULT CURRENT_TIMESTAMP\n"
                    + ")");
            jdbcTemplate.execute(
                "CREATE INDEX IF NOT EXISTS idx_widget_dashboard ON ai_td_dashboard_widget (dashboard_id)");
            // 已建表补列（幂等）：AI 提案 id，历史回放回查保存状态用
            jdbcTemplate.execute(
                "ALTER TABLE ai_td_dashboard_widget ADD COLUMN IF NOT EXISTS "
                    + "proposal_id VARCHAR(64) DEFAULT ''");
            jdbcTemplate.execute(
                "CREATE TABLE IF NOT EXISTS ai_td_dashboard_share (\n"
                    + "    id            BIGSERIAL PRIMARY KEY,\n"
                    + "    dashboard_id  BIGINT      NOT NULL,\n"
                    + "    target_type   VARCHAR(10) NOT NULL,\n"
                    + "    target_id     BIGINT      NOT NULL,\n"
                    + "    granted_by    BIGINT      NOT NULL,\n"
                    + "    created_at    TIMESTAMP   DEFAULT CURRENT_TIMESTAMP,\n"
                    + "    updated_at    TIMESTAMP   DEFAULT CURRENT_TIMESTAMP,\n"
                    + "    UNIQUE (dashboard_id, target_type, target_id)\n"
                    + ")");
            log.info("[DashboardService] 看板三表就绪（ai_td_dashboard/widget/share）");
        } catch (Exception e) {
            log.warn("[DashboardService] 看板表初始化失败: {}", e.getMessage());
        }
    }

    // ---------------------------------------------------------------- 看板 CRUD

    /** 创建看板（全公司人人可搭，登录即有权） */
    public Dashboard createDashboard(Long userId, DashboardSaveRequest request) {
        Dashboard dashboard = new Dashboard();
        dashboard.setOwnerUserId(userId);
        dashboard.setName(request.name());
        dashboard.setDescription(request.description() == null ? "" : request.description());
        dashboard.setLayoutJson("");
        dashboardMapper.insert(dashboard);
        return dashboard;
    }

    /** 更新看板基础信息与布局（仅 owner） */
    public void updateDashboard(Long userId, Long dashboardId, DashboardSaveRequest request) {
        Dashboard dashboard = requireOwned(dashboardId, userId);
        dashboard.setName(request.name());
        dashboard.setDescription(request.description() == null ? "" : request.description());
        // 布局仅在前端显式回传时更新，避免改名请求误清空布局
        if (request.layoutJson() != null) {
            dashboard.setLayoutJson(request.layoutJson());
        }
        dashboardMapper.update(dashboard);
    }

    /** 逻辑删除看板（仅 owner；卡片随看板不可见，无需级联清理） */
    public void deleteDashboard(Long userId, Long dashboardId) {
        requireOwned(dashboardId, userId);
        dashboardMapper.markDeleted(dashboardId, userId);
    }

    /** 我的看板列表（附带卡片统计与缩略预览卡片） */
    public List<DashboardListItem> listMine(Long userId) {
        return attachPreview(dashboardMapper.selectByOwner(userId));
    }

    /** 分享给我的看板列表（user 直接命中 + group 按可见部门链展开） */
    public List<DashboardListItem> listSharedWithMe(Long userId) {
        List<Long> groupIds = new ArrayList<>();
        for (Integer groupId : deptGroupService.getVisibleDeptIds(userId.intValue())) {
            groupIds.add(groupId.longValue());
        }
        List<Long> dashboardIds = shareMapper.selectSharedDashboardIds(userId, groupIds);
        if (dashboardIds.isEmpty()) {
            return List.of();
        }
        // 排除自己创建的（自己的看板已在"我的"里）
        List<Dashboard> result = new ArrayList<>();
        for (Long dashboardId : dashboardIds) {
            Dashboard dashboard = dashboardMapper.selectById(dashboardId);
            if (dashboard != null && !userId.equals(dashboard.getOwnerUserId())) {
                result.add(dashboard);
            }
        }
        return attachPreview(result);
    }

    /**
     * 列表组装：批量查全部看板卡片（一次 IN 查询防 N+1），为每个看板统计卡片数
     * 并选取第一个非 table 卡片作缩略预览；一次组装产出终态列表项。
     */
    private List<DashboardListItem> attachPreview(List<Dashboard> dashboards) {
        if (dashboards.isEmpty()) {
            return List.of();
        }

        List<Long> dashboardIds = new ArrayList<>();
        for (Dashboard dashboard : dashboards) {
            dashboardIds.add(dashboard.getId());
        }

        // 按 dashboardId 分组（SQL 已按 id 升序，组内顺序即卡片顺序）
        Map<Long, List<DashboardWidget>> widgetsByDashboard = new HashMap<>();
        for (DashboardWidget widget : widgetMapper.selectByDashboardIds(dashboardIds)) {
            widgetsByDashboard.computeIfAbsent(widget.getDashboardId(), k -> new ArrayList<>()).add(widget);
        }

        List<DashboardListItem> items = new ArrayList<>();
        for (Dashboard dashboard : dashboards) {
            List<DashboardWidget> widgets = widgetsByDashboard.getOrDefault(dashboard.getId(), List.of());
            DashboardWidget preview = null;
            for (DashboardWidget widget : widgets) {
                if (!"table".equals(widget.getChartType())) {
                    preview = widget;
                    break;
                }
            }
            items.add(new DashboardListItem(dashboard.getId(), dashboard.getOwnerUserId(), dashboard.getName(),
                    dashboard.getDescription(), dashboard.getStatus(), dashboard.getCreatedAt(),
                    dashboard.getUpdatedAt(), widgets.size(), preview));
        }
        return items;
    }

    /**
     * 看板详情（owner 或被分享者可看）：看板基础信息 + 卡片清单 + 访问角色标记。
     */
    public Map<String, Object> getDashboard(Long userId, Long dashboardId) {
        Dashboard dashboard = requireAccessible(dashboardId, userId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", dashboard.getId());
        result.put("name", dashboard.getName());
        result.put("description", dashboard.getDescription());
        result.put("layout_json", dashboard.getLayoutJson());
        result.put("owner_user_id", dashboard.getOwnerUserId());
        result.put("is_owner", userId.equals(dashboard.getOwnerUserId()));
        result.put("widgets", widgetMapper.selectByDashboard(dashboardId));
        return result;
    }

    // ---------------------------------------------------------------- 卡片 CRUD

    /** 添加卡片（仅 owner；保存前执行全套安全校验） */
    public DashboardWidget addWidget(Long userId, Long dashboardId, DashboardWidgetSaveRequest request) {
        requireOwned(dashboardId, userId);
        validateWidget(request, userId);
        return insertWidget(dashboardId, request);
    }

    /** 更新卡片（仅 owner；数据定义变更重新过保存校验） */
    public DashboardWidget updateWidget(Long userId, Long widgetId, DashboardWidgetSaveRequest request) {
        DashboardWidget existing = widgetMapper.selectById(widgetId);
        if (existing == null) {
            throw new IllegalStateException("卡片不存在或已删除");
        }
        requireOwned(existing.getDashboardId(), userId);
        validateWidget(request, userId);

        DashboardWidget widget = new DashboardWidget();
        widget.setId(widgetId);
        widget.setDashboardId(existing.getDashboardId());
        widget.setTitle(request.title());
        widget.setDataSourceType(request.dataSourceType());
        widget.setDataDefinition(request.dataDefinition().trim());
        widget.setChartType(request.chartType());
        widget.setChartOptions(orEmpty(request.chartOptions()));
        widget.setFilterSchema(orEmpty(request.filterSchema()));
        widget.setDefaultOrderBy(orEmpty(request.defaultOrderBy()));
        widget.setRefreshInterval(request.refreshInterval() == null ? 0 : request.refreshInterval());
        widgetMapper.update(widget);
        return widgetMapper.selectById(widgetId);
    }

    /** 更新卡片网格位置（拖拽回存，仅 owner） */
    public void updateWidgetPosition(Long userId, Long widgetId, String positionJson) {
        DashboardWidget widget = requireOwnedWidget(widgetId, userId);
        widgetMapper.updatePosition(widget.getId(), positionJson);
    }

    /** 删除卡片（仅 owner） */
    public void deleteWidget(Long userId, Long widgetId) {
        requireOwnedWidget(widgetId, userId);
        widgetMapper.deleteById(widgetId);
    }

    /**
     * 查询本人名下卡片概要（AI 删除提案展示归属信息用）：
     * 校验 owner 后返回卡片 id/标题与所属看板 id/名称，卡片不存在或非本人看板抛可读异常。
     */
    public Map<String, Object> findOwnedWidgetDetail(Long userId, Long widgetId) {
        String sql = "SELECT w.id AS widget_id, w.title, w.dashboard_id, d.name AS dashboard_name "
            + "FROM ai_td_dashboard_widget w JOIN ai_td_dashboard d ON d.id = w.dashboard_id "
            + "WHERE w.id = ? AND d.owner_user_id = ?";
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, widgetId, userId);
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("卡片不存在或不属于你的看板");
        }
        return rows.get(0);
    }

    /**
     * 按 AI 提案 id 批量回查保存状态（历史回放渲染组卡用）：
     * 每个 proposal_id 取最新一条保存记录（PG DISTINCT ON），仅限当前用户名下的看板。
     */
    public List<Map<String, Object>> findProposalSaveStatus(Long userId, List<String> proposalIds) {
        if (proposalIds.isEmpty()) {
            return List.of();
        }
        String placeholders = String.join(", ", java.util.Collections.nCopies(proposalIds.size(), "?"));
        String sql = "SELECT DISTINCT ON (w.proposal_id) w.proposal_id, w.id AS widget_id, "
            + "w.dashboard_id, d.name AS dashboard_name "
            + "FROM ai_td_dashboard_widget w JOIN ai_td_dashboard d ON d.id = w.dashboard_id "
            + "WHERE w.proposal_id IN (" + placeholders + ") AND d.owner_user_id = ? "
            + "ORDER BY w.proposal_id, w.id DESC";
        Object[] args = new Object[proposalIds.size() + 1];
        for (int i = 0; i < proposalIds.size(); i++) {
            args[i] = proposalIds.get(i);
        }
        args[proposalIds.size()] = userId;
        return jdbcTemplate.query(sql, (rs, rowNum) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("proposal_id", rs.getString("proposal_id"));
            row.put("widget_id", rs.getLong("widget_id"));
            row.put("dashboard_id", rs.getLong("dashboard_id"));
            row.put("dashboard_name", rs.getString("dashboard_name"));
            return row;
        }, args);
    }

    // ---------------------------------------------------------------- 分享

    /** 添加分享对象（仅 owner；幂等，已存在跳过；分享即审计留痕 granted_by） */
    public void addShare(Long userId, Long dashboardId, String targetType, Long targetId) {
        requireOwned(dashboardId, userId);
        if (!DashboardShare.TARGET_USER.equals(targetType)
                && !DashboardShare.TARGET_GROUP.equals(targetType)) {
            throw new IllegalArgumentException("targetType 只允许 user 或 group");
        }
        DashboardShare share = new DashboardShare();
        share.setDashboardId(dashboardId);
        share.setTargetType(targetType);
        share.setTargetId(targetId);
        share.setGrantedBy(userId);
        shareMapper.insert(share);
    }

    /** 移除分享（仅 owner） */
    public void removeShare(Long userId, Long dashboardId, Long shareId) {
        requireOwned(dashboardId, userId);
        shareMapper.deleteById(shareId, dashboardId);
    }

    /** 分享清单（仅 owner；含审计字段：谁在何时分享给了谁） */
    public List<DashboardShare> listShares(Long userId, Long dashboardId) {
        requireOwned(dashboardId, userId);
        return shareMapper.selectByDashboard(dashboardId);
    }

    // ---------------------------------------------------------------- 保存校验

    /**
     * 卡片保存校验入口：结构规则 + 数据源类型分支校验。
     * 校验失败抛 IllegalArgumentException，消息面向 AI 提案链路可读（模型可据此修正重提）。
     * 包外调用方：DashboardWidgetTools（propose_widget 工具复用同一套校验）。
     */
    public void validateWidget(DashboardWidgetSaveRequest request, Long userId) {
        String definition = request.dataDefinition() == null ? "" : request.dataDefinition().trim();

        if (DashboardWidget.SOURCE_SQL.equals(request.dataSourceType())) {
            validateSqlWidget(request, definition, userId);
        } else {
            validateApiWidget(definition);
        }
        validateFilterSchema(request.filterSchema());
    }

    /** SQL 型卡片校验：LIMIT 禁令 + 图表聚合/排序规则 + 全套 SQL 守卫 */
    private void validateSqlWidget(DashboardWidgetSaveRequest request, String sql, Long userId) {
        if (HAS_LIMIT.matcher(sql).find()) {
            throw new IllegalArgumentException(
                "SQL 数据定义禁止自带 LIMIT：分页与限行由看板执行层统一包装，请去掉 LIMIT 后重新提案");
        }
        String chartType = request.chartType();
        // line/bar 必须聚合出多条数据点；kpi 允许单值聚合（如 SUM 全年播放量）；table 无聚合要求
        if (("line".equals(chartType) || "bar".equals(chartType)) && !HAS_GROUP_BY.matcher(sql).find()) {
            throw new IllegalArgumentException(
                "折线/柱状卡片的数据定义必须包含 GROUP BY 聚合（图表需要多条数据点），请改写后重新提案");
        }
        if ("table".equals(chartType)) {
            String orderBy = request.defaultOrderBy();
            if (orderBy == null || orderBy.isBlank()) {
                throw new IllegalArgumentException(
                    "表格卡片必须提供 defaultOrderBy（默认排序），否则翻页会重复/丢行");
            }
            if (!ORDER_BY_FORMAT.matcher(orderBy.trim()).matches()) {
                throw new IllegalArgumentException(
                    "defaultOrderBy 格式非法，正确示例：play_count DESC, id ASC");
            }
        }
        // 全套 SQL 守卫：单条 SELECT/黑名单/库白名单/表可见性（按 owner 实时校验）/长度
        dbQueryTools.validateWidgetSql(sql, userId == null ? null : userId.intValue());
    }

    /** API 型卡片校验：dataDefinition 必须是含 path/method 的合法 JSON */
    private void validateApiWidget(String definition) {
        try {
            JsonNode node = OBJECT_MAPPER.readTree(definition);
            if (!node.isObject() || node.path("path").asText("").isBlank()
                    || node.path("method").asText("").isBlank()) {
                throw new IllegalArgumentException("API 型 dataDefinition 必须含 path 与 method 字段");
            }
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalArgumentException("API 型 dataDefinition 必须是合法 JSON：" + e.getMessage());
        }
    }

    /** filterSchema 校验：空跳过；非空必须是 JSON 数组（执行时逐参数白名单注入） */
    private void validateFilterSchema(String filterSchema) {
        if (filterSchema == null || filterSchema.isBlank()) {
            return;
        }
        try {
            JsonNode node = OBJECT_MAPPER.readTree(filterSchema);
            if (!node.isArray()) {
                throw new IllegalArgumentException("filterSchema 必须是 JSON 数组");
            }
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalArgumentException("filterSchema 必须是合法 JSON：" + e.getMessage());
        }
    }

    // ---------------------------------------------------------------- 鉴权辅助

    /** 取看板并要求 userId 为 owner（写操作鉴权） */
    private Dashboard requireOwned(Long dashboardId, Long userId) {
        Dashboard dashboard = dashboardMapper.selectById(dashboardId);
        if (dashboard == null) {
            throw new IllegalStateException("看板不存在或已删除");
        }
        if (!userId.equals(dashboard.getOwnerUserId())) {
            throw new IllegalStateException("仅看板创建者可执行此操作");
        }
        return dashboard;
    }

    /** 取看板并要求可访问（owner 本人或在分享名单内，读操作鉴权） */
    Dashboard requireAccessible(Long dashboardId, Long userId) {
        Dashboard dashboard = dashboardMapper.selectById(dashboardId);
        if (dashboard == null) {
            throw new IllegalStateException("看板不存在或已删除");
        }
        if (userId.equals(dashboard.getOwnerUserId())) {
            return dashboard;
        }
        List<Long> groupIds = new ArrayList<>();
        for (Integer groupId : deptGroupService.getVisibleDeptIds(userId.intValue())) {
            groupIds.add(groupId.longValue());
        }
        if (!shareMapper.selectSharedDashboardIds(userId, groupIds).contains(dashboardId)) {
            throw new IllegalStateException("无权访问该看板");
        }
        return dashboard;
    }

    /** 取卡片并要求 userId 为其所属看板 owner */
    private DashboardWidget requireOwnedWidget(Long widgetId, Long userId) {
        DashboardWidget widget = widgetMapper.selectById(widgetId);
        if (widget == null) {
            throw new IllegalStateException("卡片不存在或已删除");
        }
        requireOwned(widget.getDashboardId(), userId);
        return widget;
    }

    private DashboardWidget insertWidget(Long dashboardId, DashboardWidgetSaveRequest request) {
        DashboardWidget widget = new DashboardWidget();
        widget.setDashboardId(dashboardId);
        widget.setTitle(request.title());
        widget.setDataSourceType(request.dataSourceType());
        widget.setDataDefinition(request.dataDefinition().trim());
        widget.setChartType(request.chartType());
        widget.setChartOptions(orEmpty(request.chartOptions()));
        widget.setFilterSchema(orEmpty(request.filterSchema()));
        widget.setDefaultOrderBy(orEmpty(request.defaultOrderBy()));
        widget.setPositionJson(orEmpty(request.positionJson()));
        widget.setRefreshInterval(request.refreshInterval() == null ? 0 : request.refreshInterval());
        widget.setProposalId(orEmpty(request.proposalId()));
        widgetMapper.insert(widget);
        return widget;
    }

    private String orEmpty(String value) {
        return value == null ? "" : value;
    }
}
