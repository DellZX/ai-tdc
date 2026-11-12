package com.aitdc.service.health;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.aitdc.dto.ToolHealthRecord;
import com.aitdc.dto.ToolRegistryEntry;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 工具可用性探活结果存取（ai_td_tool_health）。
 *
 * <p>沿用 ToolRegistryStore 的 JdbcTemplate + 启动自愈建表模式：
 * 表不存在时自动创建，失败只告警不阻断启动。</p>
 *
 * @author ai-tdc
 * @date 2026-11-12
 */
@Component
public class ToolHealthStore {

    private static final Logger log = LoggerFactory.getLogger(ToolHealthStore.class);

    private final JdbcTemplate jdbcTemplate;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    public ToolHealthStore(@Qualifier("aiTdcDataSource") DataSource dataSource) {
        this.jdbcTemplate = new JdbcTemplate(dataSource);
    }

    /** 启动时幂等建表，与 resources/sql/tool_health.sql 同构 */
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        try {
            jdbcTemplate.execute(
                "CREATE TABLE IF NOT EXISTS ai_td_tool_health (\n"
                    + "    api_id      INTEGER PRIMARY KEY,\n"
                    + "    tool_name   VARCHAR(160) NOT NULL DEFAULT '',\n"
                    + "    path        VARCHAR(500) NOT NULL DEFAULT '',\n"
                    + "    status      VARCHAR(16)  NOT NULL DEFAULT 'unknown',\n"
                    + "    http_status INTEGER,\n"
                    + "    error_msg   VARCHAR(500),\n"
                    + "    latency_ms  INTEGER,\n"
                    + "    fail_count  INTEGER      NOT NULL DEFAULT 0,\n"
                    + "    checked_at  TIMESTAMP    NOT NULL DEFAULT now(),\n"
                    + "    updated_at  TIMESTAMP    NOT NULL DEFAULT now()\n"
                    + ")");
            log.info("ai_td_tool_health 表结构确认/补齐完成");
        } catch (Exception e) {
            // 建表失败不影响主流程，探活只跳过即可
            log.warn("ai_td_tool_health 建表失败，探活功能降级：{}", e.getMessage());
        }
    }

    /**
     * 选取本轮探活目标：仅 GET 且有分页参数（page_size / limit）的启用工具。
     * 分页参数保证能以 1 条数据安全探活；按最近探活时间升序轮转，避免每次只打前几条。
     */
    public List<ToolRegistryEntry> listProbeTargets(int limit) {
        String sql = "SELECT r.api_id, r.tool_name, r.path, r.http_method, r.param_desc\n"
            + "FROM ai_td_tool_registry r\n"
            + "LEFT JOIN ai_td_tool_health h ON h.api_id = r.api_id\n"
            + "WHERE r.status = 'enabled'\n"
            + "  AND UPPER(COALESCE(r.http_method, 'GET')) = 'GET'\n"
            + "  AND r.path NOT LIKE '/ai-tdc/%'\n"
            + "  AND r.path NOT LIKE '%{%'\n"
            + "  AND (r.param_desc::text LIKE '%page_size%' OR r.param_desc::text LIKE '%\"limit\"%')\n"
            + "ORDER BY h.checked_at ASC NULLS FIRST, r.api_id ASC\n"
            + "LIMIT ?";

        return jdbcTemplate.query(sql, (rs, rowNum) -> {
            ToolRegistryEntry entry = new ToolRegistryEntry();
            entry.setApiId(rs.getInt("api_id"));
            entry.setToolName(rs.getString("tool_name"));
            entry.setPath(rs.getString("path"));
            entry.setHttpMethod(rs.getString("http_method"));
            entry.setParamDesc(parseParamDesc(rs.getString("param_desc")));
            return entry;
        }, limit);
    }

    /** 写入探活结果：成功清零失败次数，失败累计 */
    public void upsert(ToolHealthRecord record) {
        String sql = "INSERT INTO ai_td_tool_health\n"
            + "    (api_id, tool_name, path, status, http_status, error_msg, latency_ms, fail_count, checked_at, updated_at)\n"
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, now(), now())\n"
            + "ON CONFLICT (api_id) DO UPDATE SET\n"
            + "    tool_name = EXCLUDED.tool_name,\n"
            + "    path = EXCLUDED.path,\n"
            + "    status = EXCLUDED.status,\n"
            + "    http_status = EXCLUDED.http_status,\n"
            + "    error_msg = EXCLUDED.error_msg,\n"
            + "    latency_ms = EXCLUDED.latency_ms,\n"
            + "    fail_count = CASE WHEN EXCLUDED.status = 'healthy'\n"
            + "                     THEN 0 ELSE ai_td_tool_health.fail_count + 1 END,\n"
            + "    checked_at = now(),\n"
            + "    updated_at = now()";

        jdbcTemplate.update(sql,
            record.getApiId(), record.getToolName(), record.getPath(), record.getStatus(),
            record.getHttpStatus(), record.getErrorMsg(), record.getLatencyMs(),
            "healthy".equals(record.getStatus()) ? 0 : 1);
    }

    /** 管理页列表：异常优先，其次最近探活 */
    public List<ToolHealthRecord> listRecent(int limit) {
        String sql = "SELECT api_id, tool_name, path, status, http_status, error_msg,\n"
            + "       latency_ms, fail_count, checked_at\n"
            + "FROM ai_td_tool_health\n"
            + "ORDER BY CASE WHEN status = 'healthy' THEN 1 ELSE 0 END, checked_at DESC\n"
            + "LIMIT ?";

        return jdbcTemplate.query(sql, (rs, rowNum) -> {
            ToolHealthRecord record = new ToolHealthRecord();
            record.setApiId(rs.getInt("api_id"));
            record.setToolName(rs.getString("tool_name"));
            record.setPath(rs.getString("path"));
            record.setStatus(rs.getString("status"));
            record.setHttpStatus(getNullableInt(rs, "http_status"));
            record.setErrorMsg(rs.getString("error_msg"));
            record.setLatencyMs(getNullableInt(rs, "latency_ms"));
            record.setFailCount(rs.getInt("fail_count"));
            record.setCheckedAt(rs.getTimestamp("checked_at").toLocalDateTime());
            return record;
        }, limit);
    }

    private Map<String, String> parseParamDesc(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, String>>() {});
        } catch (Exception e) {
            // 参数描述损坏不阻断探活，按无参处理
            return Map.of();
        }
    }

    private Integer getNullableInt(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }
}
