package com.aitdc.service.dashboard.push;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;

import com.aitdc.dto.DashboardPushConfigRequest;

import jakarta.annotation.PostConstruct;

/**
 * 看板定时推送配置/日志服务：两张 PG 表的 CRUD 与幂等建表。
 *
 * <p>表初始化沿用看板域既有做法（{@link com.aitdc.service.dashboard.DashboardService}）：
 * 启动时 CREATE TABLE IF NOT EXISTS，免手工执行 SQL。本类只做数据读写与校验，
 * 推送执行编排在 {@link DashboardPushExecutor}，调度在 {@link DashboardPushScheduler}。</p>
 *
 * @author ai-tdc
 * @date 2026-11-13
 */
@Service
public class DashboardPushService {

    private static final Logger log = LoggerFactory.getLogger(DashboardPushService.class);

    private final JdbcTemplate jdbcTemplate;

    public DashboardPushService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 幂等建表：推送配置 + 推送日志 */
    @PostConstruct
    public void initTables() {
        try {
            jdbcTemplate.execute(
                "CREATE TABLE IF NOT EXISTS ai_td_dashboard_push_config (\n"
                    + "    id              BIGSERIAL PRIMARY KEY,\n"
                    + "    dashboard_id    BIGINT       NOT NULL,\n"
                    + "    task_name       VARCHAR(100) NOT NULL,\n"
                    + "    cron_expr       VARCHAR(50)  NOT NULL,\n"
                    + "    receive_type    VARCHAR(10)  NOT NULL,\n"
                    + "    receive_id      VARCHAR(64)  NOT NULL,\n"
                    + "    ai_comment      SMALLINT     NOT NULL DEFAULT 1,\n"
                    + "    widget_ids      VARCHAR(500) DEFAULT '',\n"
                    + "    enabled         SMALLINT     NOT NULL DEFAULT 1,\n"
                    + "    creator_user_id BIGINT       NOT NULL,\n"
                    + "    last_push_at    TIMESTAMP,\n"
                    + "    created_at      TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,\n"
                    + "    updated_at      TIMESTAMP    DEFAULT CURRENT_TIMESTAMP\n"
                    + ")");
            jdbcTemplate.execute(
                "CREATE INDEX IF NOT EXISTS idx_push_config_dashboard "
                    + "ON ai_td_dashboard_push_config (dashboard_id, enabled)");
            jdbcTemplate.execute(
                "CREATE TABLE IF NOT EXISTS ai_td_dashboard_push_log (\n"
                    + "    id         BIGSERIAL PRIMARY KEY,\n"
                    + "    config_id  BIGINT      NOT NULL,\n"
                    + "    status     VARCHAR(20) NOT NULL,\n"
                    + "    error_msg  TEXT        DEFAULT '',\n"
                    + "    cost_ms    BIGINT      DEFAULT 0,\n"
                    + "    image_size INT         DEFAULT 0,\n"
                    + "    pushed_at  TIMESTAMP   DEFAULT CURRENT_TIMESTAMP\n"
                    + ")");
            jdbcTemplate.execute(
                "CREATE INDEX IF NOT EXISTS idx_push_log_config "
                    + "ON ai_td_dashboard_push_log (config_id, id)");
            log.info("[DashboardPush] 推送两表就绪（ai_td_dashboard_push_config/log）");
        } catch (Exception e) {
            log.warn("[DashboardPush] 推送表初始化失败: {}", e.getMessage());
        }
    }

    // ---------------------------------------------------------------- 配置 CRUD

    /** 某看板的推送任务清单（仅 owner 可看） */
    public List<Map<String, Object>> listConfigs(Long userId, Long dashboardId) {
        requireDashboardOwner(userId, dashboardId);
        return jdbcTemplate.queryForList(
            "SELECT id, dashboard_id AS \"dashboardId\", task_name AS \"taskName\", cron_expr AS \"cronExpr\", "
                + "receive_type AS \"receiveType\", receive_id AS \"receiveId\", ai_comment AS \"aiComment\", "
                + "widget_ids AS \"widgetIds\", enabled, creator_user_id AS \"creatorUserId\", "
                + "last_push_at AS \"lastPushAt\", created_at AS \"createdAt\", updated_at AS \"updatedAt\" "
                + "FROM ai_td_dashboard_push_config WHERE dashboard_id = ? ORDER BY id", dashboardId);
    }

    /** 新建/更新推送配置（仅 dashboard owner；cron 非法直接拒绝） */
    public Long saveConfig(Long userId, DashboardPushConfigRequest request) {
        requireDashboardOwner(userId, request.dashboardId());
        validateCron(request.cronExpr());
        int aiComment = Boolean.FALSE.equals(request.aiComment()) ? 0 : 1;
        int enabled = Boolean.FALSE.equals(request.enabled()) ? 0 : 1;
        String widgetIds = request.widgetIds() == null ? "" : request.widgetIds();
        if (request.id() == null) {
            jdbcTemplate.update(
                "INSERT INTO ai_td_dashboard_push_config "
                    + "(dashboard_id, task_name, cron_expr, receive_type, receive_id, ai_comment, widget_ids, "
                    + "enabled, creator_user_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                request.dashboardId(), request.taskName(), request.cronExpr(), request.receiveType(),
                request.receiveId(), aiComment, widgetIds, enabled, userId);
            return jdbcTemplate.queryForObject(
                "SELECT id FROM ai_td_dashboard_push_config WHERE dashboard_id = ? AND task_name = ? "
                    + "ORDER BY id DESC LIMIT 1", Long.class, request.dashboardId(), request.taskName());
        }
        jdbcTemplate.update(
            "UPDATE ai_td_dashboard_push_config SET task_name = ?, cron_expr = ?, receive_type = ?, "
                + "receive_id = ?, ai_comment = ?, widget_ids = ?, enabled = ?, updated_at = CURRENT_TIMESTAMP "
                + "WHERE id = ? AND creator_user_id = ?",
            request.taskName(), request.cronExpr(), request.receiveType(), request.receiveId(),
            aiComment, widgetIds, enabled, request.id(), userId);
        return request.id();
    }

    /** 删除推送配置（仅创建者；连带清理其历史日志） */
    public void deleteConfig(Long userId, Long configId) {
        requireConfigOwner(userId, configId);
        jdbcTemplate.update("DELETE FROM ai_td_dashboard_push_log WHERE config_id = ?", configId);
        jdbcTemplate.update("DELETE FROM ai_td_dashboard_push_config WHERE id = ?", configId);
    }

    /** 按配置 id 查配置行（调度器/执行器内部用） */
    public Map<String, Object> getConfig(Long configId) {
        try {
            return jdbcTemplate.queryForMap(
                "SELECT id, dashboard_id AS \"dashboardId\", task_name AS \"taskName\", cron_expr AS \"cronExpr\", "
                    + "receive_type AS \"receiveType\", receive_id AS \"receiveId\", ai_comment AS \"aiComment\", "
                    + "widget_ids AS \"widgetIds\", enabled, creator_user_id AS \"creatorUserId\" "
                    + "FROM ai_td_dashboard_push_config WHERE id = ?", configId);
        } catch (EmptyResultDataAccessException e) {
            throw new IllegalArgumentException("推送任务不存在或已删除");
        }
    }

    /** 全部启用中的配置（调度器每分钟扫描） */
    public List<Map<String, Object>> listEnabledConfigs() {
        return jdbcTemplate.queryForList(
            "SELECT id, dashboard_id AS \"dashboardId\", task_name AS \"taskName\", cron_expr AS \"cronExpr\", "
                + "receive_type AS \"receiveType\", receive_id AS \"receiveId\", ai_comment AS \"aiComment\", "
                + "widget_ids AS \"widgetIds\", creator_user_id AS \"creatorUserId\" "
                + "FROM ai_td_dashboard_push_config WHERE enabled = 1");
    }

    // ---------------------------------------------------------------- 推送日志

    /** 写一条推送日志；消息超长截断防撑爆 TEXT 检索 */
    public void insertLog(Long configId, String status, String errorMsg, long costMs, int imageSize) {
        String truncated = errorMsg == null ? "" : (errorMsg.length() > 2000 ? errorMsg.substring(0, 2000) : errorMsg);
        jdbcTemplate.update(
            "INSERT INTO ai_td_dashboard_push_log (config_id, status, error_msg, cost_ms, image_size) "
                + "VALUES (?, ?, ?, ?, ?)", configId, status, truncated, costMs, imageSize);
    }

    /** 回写配置最近推送时间（成功/失败都写,供前端展示与调度参考） */
    public void updateLastPush(Long configId) {
        jdbcTemplate.update(
            "UPDATE ai_td_dashboard_push_config SET last_push_at = CURRENT_TIMESTAMP, "
                + "updated_at = CURRENT_TIMESTAMP WHERE id = ?", configId);
    }

    /** 某配置的推送历史（仅创建者可看） */
    public List<Map<String, Object>> listLogs(Long userId, Long configId) {
        requireConfigOwner(userId, configId);
        return jdbcTemplate.queryForList(
            "SELECT id, config_id AS \"configId\", status, error_msg AS \"errorMsg\", cost_ms AS \"costMs\", "
                + "image_size AS \"imageSize\", pushed_at AS \"pushedAt\" "
                + "FROM ai_td_dashboard_push_log WHERE config_id = ? ORDER BY id DESC LIMIT 20", configId);
    }

    // ---------------------------------------------------------------- 内部校验

    /** 校验看板存在且调用者是 owner（数据权限口径与看板 CRUD 一致） */
    public void requireDashboardOwner(Long userId, Long dashboardId) {
        Long ownerId = queryDashboardOwnerId(dashboardId);
        if (!ownerId.equals(userId)) {
            throw new IllegalArgumentException("仅看板所有者可管理推送任务");
        }
    }

    /** 查看板 owner（快照接口取执行身份也用它） */
    public Long queryDashboardOwnerId(Long dashboardId) {
        try {
            return jdbcTemplate.queryForObject(
                "SELECT owner_user_id FROM ai_td_dashboard WHERE id = ?", Long.class, dashboardId);
        } catch (EmptyResultDataAccessException e) {
            throw new IllegalArgumentException("看板不存在或已删除");
        }
    }

    /** 配置存在性 + 创建者归属校验 */
    public void requireConfigOwner(Long userId, Long configId) {
        Long creator;
        try {
            creator = jdbcTemplate.queryForObject(
                "SELECT creator_user_id FROM ai_td_dashboard_push_config WHERE id = ?", Long.class, configId);
        } catch (EmptyResultDataAccessException e) {
            throw new IllegalArgumentException("推送任务不存在或已删除");
        }
        if (!creator.equals(userId)) {
            throw new IllegalArgumentException("仅推送任务创建者可操作");
        }
    }

    /** cron 表达式可解析性校验（Spring CronExpression 口径，与调度器一致） */
    public void validateCron(String cronExpr) {
        try {
            CronExpression.parse(cronExpr);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("推送频率表达式非法: " + e.getMessage());
        }
    }

    /** 解析配置行里的卡片 id 白名单（空 = 全部卡片,返回 null 表示不过滤） */
    public List<Long> parseWidgetIds(Object widgetIdsValue) {
        String raw = widgetIdsValue == null ? "" : widgetIdsValue.toString().trim();
        if (raw.isEmpty()) {
            return null;
        }
        List<Long> ids = new ArrayList<>();
        for (String part : raw.split(",")) {
            if (!part.isBlank()) {
                ids.add(Long.parseLong(part.trim()));
            }
        }
        return ids;
    }
}
