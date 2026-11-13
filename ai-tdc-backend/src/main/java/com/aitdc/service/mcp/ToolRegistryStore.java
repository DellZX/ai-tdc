package com.aitdc.service.mcp;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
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
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;

import com.aitdc.dto.ToolRegistryEntry;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 工具元数据注册中心仓库（PG + pgvector）。
 *
 * <p>承载静态/动态工具统一的元数据地基：检索主文本（description + keywords）、
 * 调用参数描述（param_desc JSONB）与可选语义向量。对齐 {@code TableMetaStore}
 * 的 JdbcTemplate + 启动自愈建表模式：</p>
 * <ul>
 *   <li>upsertAuto：启动自动登记/动态同步入口，保留 source=manual 的人工修改</li>
 *   <li>updateEditable：管理页人工编辑，同时把 source 置 manual 防止自动同步覆盖</li>
 *   <li>向量文本 = tool_name + description + keywords + param_desc，与检索同源</li>
 * </ul>
 *
 * @author ai-tdc
 * @date 2026-10-10
 */
@Component
public class ToolRegistryStore {

    private static final Logger log = LoggerFactory.getLogger(ToolRegistryStore.class);

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    public ToolRegistryStore(@Qualifier("aiTdcDataSource") DataSource dataSource) {
        this(new JdbcTemplate(dataSource));
    }

    /** 包内测试构造器 */
    ToolRegistryStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 启动时幂等建表（与 sql/tool_registry_upgrade.sql 同构，对齐 PgVectorStore 自愈模式） */
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        try {
            jdbcTemplate.execute(
                "CREATE TABLE IF NOT EXISTS ai_td_tool_registry (\n"
                    + "    id          BIGSERIAL PRIMARY KEY,\n"
                    + "    api_id      INTEGER       NOT NULL,\n"
                    + "    tool_name   VARCHAR(160)  NOT NULL DEFAULT '',\n"
                    + "    description VARCHAR(2000) NOT NULL DEFAULT '',\n"
                    + "    keywords    VARCHAR(500)  NOT NULL DEFAULT '',\n"
                    + "    param_desc  JSONB         DEFAULT '{}',\n"
                    + "    status      VARCHAR(16)   NOT NULL DEFAULT 'enabled',\n"
                    + "    source      VARCHAR(16)   NOT NULL DEFAULT 'auto_dynamic',\n"
                    + "    http_method VARCHAR(8)    NOT NULL DEFAULT '',\n"
                    + "    path        VARCHAR(512)  NOT NULL DEFAULT '',\n"
                    + "    operation_names VARCHAR(2000) NOT NULL DEFAULT '',\n"
                    + "    embedding   vector(1536),\n"
                    + "    created_at  TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,\n"
                    + "    updated_at  TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP\n"
                    + ")"
            );
            // 历史结构迁移：清退静态行后删除 tool_key/tool_type 冗余列，唯一键改用 api_id
            if (hasColumn("tool_type")) {
                jdbcTemplate.update("DELETE FROM ai_td_tool_registry WHERE tool_type = 'static'");
            }
            jdbcTemplate.update("DELETE FROM ai_td_tool_registry WHERE api_id IS NULL");
            jdbcTemplate.execute("ALTER TABLE ai_td_tool_registry DROP COLUMN IF EXISTS tool_key");
            jdbcTemplate.execute("ALTER TABLE ai_td_tool_registry DROP COLUMN IF EXISTS tool_type");
            jdbcTemplate.execute("DROP INDEX IF EXISTS idx_tool_registry_type_status");
            jdbcTemplate.execute("DROP INDEX IF EXISTS idx_tool_registry_api_id");
            jdbcTemplate.execute(
                "CREATE UNIQUE INDEX IF NOT EXISTS uk_tool_registry_api_id "
                    + "ON ai_td_tool_registry (api_id)"
            );
            jdbcTemplate.execute(
                "CREATE INDEX IF NOT EXISTS idx_tool_registry_status "
                    + "ON ai_td_tool_registry (status)"
            );
            jdbcTemplate.execute(
                "CREATE INDEX IF NOT EXISTS idx_tool_registry_embedding "
                    + "ON ai_td_tool_registry USING hnsw (embedding vector_cosine_ops)"
            );
            // 调用定义与权限判定列（运行时脱离 backend_api 的关键：method/path/operation 名集合）
            jdbcTemplate.execute(
                "ALTER TABLE ai_td_tool_registry ADD COLUMN IF NOT EXISTS http_method VARCHAR(8) NOT NULL DEFAULT ''"
            );
            jdbcTemplate.execute(
                "ALTER TABLE ai_td_tool_registry ADD COLUMN IF NOT EXISTS path VARCHAR(512) NOT NULL DEFAULT ''"
            );
            jdbcTemplate.execute(
                "ALTER TABLE ai_td_tool_registry ADD COLUMN IF NOT EXISTS operation_names VARCHAR(2000) NOT NULL DEFAULT ''"
            );
            log.info("[ToolRegistryStore] 工具注册中心就绪（ai_td_tool_registry）");
        } catch (Exception e) {
            log.warn("[ToolRegistryStore] 注册表初始化失败: {}", e.getMessage());
        }
    }

    /** 自动登记/同步入口：api_id 唯一冲突键，manual/ai 生成内容不被覆盖，调用定义与权限字段以自动侧为准 */
    public void upsertAuto(ToolRegistryEntry entry) {
        jdbcTemplate.update(
            "INSERT INTO ai_td_tool_registry "
                + "(api_id, tool_name, description, keywords, param_desc, status, source, "
                + "http_method, path, operation_names) "
                + "VALUES (?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?, ?) "
                + "ON CONFLICT (api_id) DO UPDATE SET "
                + "tool_name = EXCLUDED.tool_name, "
                + "http_method = EXCLUDED.http_method, "
                + "path = EXCLUDED.path, "
                + "operation_names = EXCLUDED.operation_names, "
                + "description = CASE WHEN ai_td_tool_registry.source IN ('manual', 'ai') "
                + "    THEN ai_td_tool_registry.description ELSE EXCLUDED.description END, "
                + "keywords = CASE WHEN ai_td_tool_registry.source IN ('manual', 'ai') "
                + "    THEN ai_td_tool_registry.keywords ELSE EXCLUDED.keywords END, "
                + "param_desc = CASE WHEN ai_td_tool_registry.source IN ('manual', 'ai') "
                + "    THEN ai_td_tool_registry.param_desc ELSE EXCLUDED.param_desc END, "
                + "status = CASE WHEN ai_td_tool_registry.source IN ('manual', 'ai') "
                + "    THEN ai_td_tool_registry.status ELSE EXCLUDED.status END, "
                + "source = CASE WHEN ai_td_tool_registry.source IN ('manual', 'ai') "
                + "    THEN ai_td_tool_registry.source ELSE EXCLUDED.source END, "
                + "updated_at = CURRENT_TIMESTAMP",
            entry.getApiId(), entry.getToolName(),
            entry.getDescription(), entry.getKeywords(), toJson(entry.getParamDesc()),
            entry.getStatus() == null ? "enabled" : entry.getStatus(), entry.getSource(),
            entry.getHttpMethod(), entry.getPath(), entry.getOperationNames()
        );
    }

    /** 管理页编辑：source 置 manual，自动同步不再覆盖人工修改 */
    public int updateEditable(Integer id, String description, String keywords,
            Map<String, String> paramDesc, String status) {
        return jdbcTemplate.update(
            "UPDATE ai_td_tool_registry SET description = ?, keywords = ?, "
                + "param_desc = ?::jsonb, status = ?, source = 'manual', "
                + "embedding = NULL, updated_at = CURRENT_TIMESTAMP "
                + "WHERE id = ?",
            description, keywords, toJson(paramDesc), status, id
        );
    }

    /** 单条删除（主要用于动态工具下线后的清理） */
    public void delete(Integer id) {
        jdbcTemplate.update("DELETE FROM ai_td_tool_registry WHERE id = ?", id);
    }

    /** 按 id 查单条（管理页编辑回写向量需要整行，用于重建检索文本） */
    public ToolRegistryEntry findById(Integer id) {
        List<ToolRegistryEntry> list = jdbcTemplate.query(
            baseSelect() + " WHERE id = ?", rowMapper(), id
        );
        return list.isEmpty() ? null : list.get(0);
    }

    /** 按 backend_api.id 查动态条目（api_id 唯一，一条；保留取最新兜底防御历史脏数据） */
    public ToolRegistryEntry findLatestByApiId(Integer apiId) {
        List<ToolRegistryEntry> list = jdbcTemplate.query(
            baseSelect() + " WHERE api_id = ? ORDER BY id DESC LIMIT 1",
            rowMapper(), apiId
        );
        return list.isEmpty() ? null : list.get(0);
    }

    /**
     * 批量按 api_id 取启用条目（动态工具描述覆盖用，避免逐条查库）。
     * apiId 为库内整型主键来源，无注入面。
     */
    public Map<Integer, ToolRegistryEntry> findEnabledByApiIds(Collection<Integer> apiIds) {
        if (apiIds == null || apiIds.isEmpty()) {
            return Map.of();
        }
        List<String> idTexts = new ArrayList<>(apiIds.size());
        for (Integer apiId : apiIds) {
            idTexts.add(String.valueOf(apiId));
        }
        List<ToolRegistryEntry> rows = jdbcTemplate.query(
            baseSelect() + " WHERE status = 'enabled' AND api_id IN ("
                + String.join(",", idTexts) + ")",
            rowMapper()
        );
        Map<Integer, ToolRegistryEntry> byApiId = new HashMap<>();
        for (ToolRegistryEntry row : rows) {
            byApiId.putIfAbsent(row.getApiId(), row);
        }
        return byApiId;
    }

    /** 全量启用条目（语义重建/向量兜底遍历用） */
    public List<ToolRegistryEntry> listEnabled() {
        return jdbcTemplate.query(
            baseSelect() + " WHERE status = 'enabled' ORDER BY id", rowMapper()
        );
    }

    /** 启用且尚未建向量的条目（定时同步后的增量向量化数据源） */
    public List<ToolRegistryEntry> listEnabledMissingEmbedding() {
        return jdbcTemplate.query(
            baseSelect() + " WHERE status = 'enabled' AND embedding IS NULL ORDER BY id", rowMapper()
        );
    }

    /**
     * 启用且检索内容待 AI 生成（keywords 或 param_desc 为空）的条目，limit 限制单轮生成量。
     * 排除 source=manual：人工校对过的条目（含无参数接口 param_desc={}）禁止被 LLM 覆盖。
     */
    public List<ToolRegistryEntry> listEnabledMissingAi(int limit) {
        return jdbcTemplate.query(
            baseSelect() + " WHERE status = 'enabled' AND source <> 'manual' "
                + "AND (keywords = '' OR keywords IS NULL OR param_desc = '{}' OR param_desc IS NULL) "
                + "ORDER BY id LIMIT ?",
            rowMapper(), limit
        );
    }

    /**
     * AI 生成结果回写：description/keywords/param_desc 整体覆盖，source 置 ai
     * （自动同步不再覆盖 ai 内容），向量置 NULL 等待增量重建。
     */
    public int updateAiGenerated(Integer id, String description, String keywords,
            Map<String, String> paramDesc) {
        return jdbcTemplate.update(
            "UPDATE ai_td_tool_registry SET description = ?, keywords = ?, "
                + "param_desc = ?::jsonb, source = 'ai', embedding = NULL, "
                + "updated_at = CURRENT_TIMESTAMP WHERE id = ?",
            description, keywords, toJson(paramDesc), id
        );
    }

    /** 管理页分页：keyword 模糊匹配名称/描述/关键词/路径 */
    public List<ToolRegistryEntry> listPage(String keyword, String status, int offset, int limit) {
        StringBuilder sql = new StringBuilder(baseSelect());
        List<Object> args = new ArrayList<>();
        appendWhere(sql, args, keyword, status);
        sql.append(" ORDER BY tool_name LIMIT ? OFFSET ?");
        args.add(limit);
        args.add(offset);
        return jdbcTemplate.query(sql.toString(), rowMapper(), args.toArray());
    }

    /** 管理页分页 count（与 listPage 同口径） */
    public int countPage(String keyword, String status) {
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM ai_td_tool_registry");
        List<Object> args = new ArrayList<>();
        appendWhere(sql, args, keyword, status);
        Integer count = jdbcTemplate.queryForObject(sql.toString(), Integer.class, args.toArray());
        return count == null ? 0 : count;
    }

    /** 语义检索：按向量距离升序，distance 填入 entry 供调用方精排 */
    public List<ToolRegistryEntry> searchByVector(float[] queryVector, int limit) {
        // 列清单不含 FROM：向量检索需在列尾追加 distance 列，复用表名会拼出双 FROM
        String sql = baseColumns() + ", embedding <=> ?::vector AS distance "
            + "FROM ai_td_tool_registry WHERE status = 'enabled' AND embedding IS NOT NULL "
            + "ORDER BY distance LIMIT ?";
        return jdbcTemplate.query(sql, rowMapperWithDistance(), toPgVector(queryVector), limit);
    }

    /** 单条重建向量：文本 = 名称 + 描述 + 关键词 + 参数描述 */
    public void updateEmbedding(Integer id, float[] embedding) {
        jdbcTemplate.update(
            "UPDATE ai_td_tool_registry SET embedding = ?::vector, updated_at = CURRENT_TIMESTAMP "
                + "WHERE id = ?",
            toPgVector(embedding), id
        );
    }

    /** 组装向量输入文本（与检索主文本同源，改字段需同步 rebuildEmbedding 调用方） */
    public String buildEmbeddingText(ToolRegistryEntry entry) {
        StringBuilder sb = new StringBuilder();
        sb.append(entry.getToolName() == null ? "" : entry.getToolName()).append('\n');
        sb.append(entry.getDescription() == null ? "" : entry.getDescription()).append('\n');
        sb.append(entry.getKeywords() == null ? "" : entry.getKeywords()).append('\n');
        if (entry.getParamDesc() != null) {
            entry.getParamDesc().forEach((name, desc) ->
                sb.append(name).append(':').append(desc == null ? "" : desc).append(' '));
        }
        return sb.toString();
    }

    private String baseSelect() {
        return baseColumns() + " FROM ai_td_tool_registry";
    }

    /** 列清单（不含 FROM）：普通查询与向量检索共用，向量检索需追加 distance 列 */
    private String baseColumns() {
        return "SELECT id, api_id, tool_name, description, keywords, "
            + "param_desc::text AS param_desc, status, source, "
            + "http_method, path, operation_names, "
            + "(embedding IS NOT NULL) AS has_embedding, updated_at";
    }

    private void appendWhere(StringBuilder sql, List<Object> args,
            String keyword, String status) {
        sql.append(" WHERE 1 = 1");
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (tool_name ILIKE ? OR description ILIKE ? OR keywords ILIKE ? OR path ILIKE ?)");
            String like = "%" + keyword.trim() + "%";
            args.add(like);
            args.add(like);
            args.add(like);
            args.add(like);
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND status = ?");
            args.add(status);
        }
    }

    private RowMapper<ToolRegistryEntry> rowMapper() {
        return (rs, rowNum) -> mapRow(rs, false);
    }

    private RowMapper<ToolRegistryEntry> rowMapperWithDistance() {
        // 向量检索 SQL 的 select 尾部多了 distance 列，需独立映射
        return (rs, rowNum) -> mapRow(rs, true);
    }

    private ToolRegistryEntry mapRow(ResultSet rs, boolean withDistance) throws SQLException {
        ToolRegistryEntry entry = new ToolRegistryEntry();
        entry.setId(rs.getInt("id"));
        int apiId = rs.getInt("api_id");
        entry.setApiId(rs.wasNull() ? null : apiId);
        entry.setToolName(rs.getString("tool_name"));
        entry.setDescription(rs.getString("description"));
        entry.setKeywords(rs.getString("keywords"));
        entry.setParamDesc(parseParamDesc(rs.getString("param_desc")));
        // 原始 JSON 字符串同步带上：响应用字符串输出，防止前端把 snake_case 参数名转 camelCase
        entry.setParamDescJson(rs.getString("param_desc"));
        entry.setStatus(rs.getString("status"));
        entry.setSource(rs.getString("source"));
        entry.setHttpMethod(rs.getString("http_method"));
        entry.setPath(rs.getString("path"));
        entry.setOperationNames(rs.getString("operation_names"));
        entry.setHasEmbedding(rs.getBoolean("has_embedding"));
        entry.setUpdatedAt(rs.getTimestamp("updated_at").toLocalDateTime());
        if (withDistance) {
            entry.setDistance(rs.getDouble("distance"));
        }
        return entry;
    }

    private Map<String, String> parseParamDesc(String json) {
        if (json == null || json.isBlank()) {
            return new HashMap<>();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, String>>() { });
        } catch (Exception e) {
            log.warn("[ToolRegistryStore] param_desc 解析失败: {}", e.getMessage());
            return new HashMap<>();
        }
    }

    private String toJson(Map<String, String> paramDesc) {
        if (paramDesc == null || paramDesc.isEmpty()) {
            return "{}";
        }
        try {
            return objectMapper.writeValueAsString(paramDesc);
        } catch (Exception e) {
            log.warn("[ToolRegistryStore] param_desc 序列化失败: {}", e.getMessage());
            return "{}";
        }
    }

    /** 列存在性检查（历史表结构迁移用，information_schema 查询无注入面） */
    private boolean hasColumn(String column) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM information_schema.columns "
                + "WHERE table_name = 'ai_td_tool_registry' AND column_name = ?",
            Integer.class, column
        );
        return count != null && count > 0;
    }

    private String toPgVector(float[] vector) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(vector[i]);
        }
        return sb.append(']').toString();
    }
}
