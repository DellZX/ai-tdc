package com.aitdc.rag;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * ClickHouse 表元数据仓库（PG + pgvector）。
 *
 * <p>承载"表精准定位"的地基层：每张业务表一条记录（中文描述/业务域/同义词关键词/
 * 大表提示/列结构），文本 embedding 后供 {@code searchTables} 工具语义检索。
 * 元数据由 {@link TableMetaSyncService} 从 ClickHouse system 表读取结构并经 LLM 批量生成。</p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Component
public class TableMetaStore {

    private static final Logger log = LoggerFactory.getLogger(TableMetaStore.class);

    private final JdbcTemplate jdbcTemplate;
    private final org.springframework.ai.embedding.EmbeddingModel embeddingModel;

    public TableMetaStore(@Qualifier("aiTdcDataSource") DataSource dataSource,
                          org.springframework.ai.embedding.EmbeddingModel embeddingModel) {
        this.jdbcTemplate = new JdbcTemplate(dataSource);
        this.embeddingModel = embeddingModel;
    }

    /** 启动时幂等建表（对齐 PgVectorStore 的自动升级模式） */
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        try {
            jdbcTemplate.execute(
                "CREATE TABLE IF NOT EXISTS ai_td_table_meta (\n"
                    + "    id            BIGSERIAL PRIMARY KEY,\n"
                    + "    database_name VARCHAR(100)  NOT NULL,\n"
                    + "    table_name    VARCHAR(200)  NOT NULL,\n"
                    + "    table_comment TEXT          DEFAULT '',\n"
                    + "    business_domain VARCHAR(100) DEFAULT '',\n"
                    + "    keywords      TEXT          DEFAULT '',\n"
                    + "    is_big_table  BOOLEAN       DEFAULT FALSE,\n"
                    + "    big_table_hint TEXT         DEFAULT '',\n"
                    + "    columns_json  TEXT          DEFAULT '',\n"
                    + "    total_rows    BIGINT        DEFAULT 0,\n"
                    + "    embedding     vector(1536),\n"
                    + "    updated_at    TIMESTAMP     DEFAULT CURRENT_TIMESTAMP,\n"
                    + "    UNIQUE (database_name, table_name)\n"
                    + ")"
            );
            jdbcTemplate.execute(
                "CREATE INDEX IF NOT EXISTS idx_table_meta_embedding "
                    + "ON ai_td_table_meta USING hnsw (embedding vector_cosine_ops)"
            );
            // 表级白名单标志：TRUE=对 AI 开放（可见可查）。存量表默认 TRUE 保证平滑上线，
            // 治理方式为管理员按表 UPDATE 为 FALSE（60 秒内自动生效，无需重启）
            jdbcTemplate.execute(
                "ALTER TABLE ai_td_table_meta "
                    + "ADD COLUMN IF NOT EXISTS whitelisted BOOLEAN NOT NULL DEFAULT TRUE"
            );
            log.info("[TableMetaStore] 表元数据仓库就绪（ai_td_table_meta）");
        } catch (Exception e) {
            log.warn("[TableMetaStore] 元数据表初始化失败: {}", e.getMessage());
        }
    }

    /** 库名 + 表名 + 描述等拼成可检索文本，再转 pgvector 字符串字面量 */
    private String toPgVector(float[] embedding) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < embedding.length; i++) {
            if (i > 0) sb.append(",");
            sb.append(embedding[i]);
        }
        return sb.append("]").toString();
    }

    /**
     * 新增或更新一张表的元数据（UPSERT，按 库名+表名 唯一键）。
     *
     * <p>注意：不写 whitelisted 列——新表走列默认值 TRUE（开放），存量表冲突更新时
     * 不覆盖管理员手工关闭的白名单标志。</p>
     */
    public void upsert(String database, String table, String comment, String domain, String keywords,
                       boolean bigTable, String bigHint, String columnsJson, long totalRows, float[] embedding) {
        jdbcTemplate.update(
            "INSERT INTO ai_td_table_meta (database_name, table_name, table_comment, business_domain, "
                + "keywords, is_big_table, big_table_hint, columns_json, total_rows, embedding, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?::vector, CURRENT_TIMESTAMP) "
                + "ON CONFLICT (database_name, table_name) DO UPDATE SET "
                + "table_comment = EXCLUDED.table_comment, business_domain = EXCLUDED.business_domain, "
                + "keywords = EXCLUDED.keywords, is_big_table = EXCLUDED.is_big_table, "
                + "big_table_hint = EXCLUDED.big_table_hint, columns_json = EXCLUDED.columns_json, "
                + "total_rows = EXCLUDED.total_rows, embedding = EXCLUDED.embedding, "
                + "updated_at = CURRENT_TIMESTAMP",
            database, table, comment, domain, keywords, bigTable, bigHint, columnsJson, totalRows,
            embedding == null ? null : toPgVector(embedding)
        );
    }

    /**
     * 按问题语义检索最相关的 N 张表（问题文本内部转 embedding），返回给模型的紧凑文本。
     */
    public String searchAsText(String query, int topK) {
        return searchAsText(embeddingModel.embed(query), topK);
    }

    /**
     * 按问题语义检索最相关的 N 张表，返回给模型的紧凑文本。
     */
    public String searchAsText(float[] queryEmbedding, int topK) {
        String qv = toPgVector(queryEmbedding);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            "SELECT database_name, table_name, table_comment, business_domain, keywords, "
                + "is_big_table, big_table_hint, total_rows, "
                + "(embedding::vector <=> ?::vector) AS distance "
                + "FROM ai_td_table_meta WHERE embedding IS NOT NULL AND whitelisted "
                + "ORDER BY embedding::vector <=> ?::vector LIMIT ?",
            qv, qv, topK
        );

        if (rows.isEmpty()) {
            return "元数据库为空，请管理员先执行表元数据同步（POST /ai-tdc/table-meta/sync）。"
                    + "可暂时用 listDbTables 浏览表清单。";
        }

        StringBuilder sb = new StringBuilder("与问题最相关的 ").append(rows.size()).append(" 张表：\n");
        for (Map<String, Object> row : rows) {
            sb.append("- ").append(row.get("database_name")).append(".").append(row.get("table_name"));
            if (Boolean.TRUE.equals(row.get("is_big_table"))) {
                sb.append("【亿级大表：").append(row.get("big_table_hint")).append("】");
            }
            sb.append("\n  用途：").append(row.get("table_comment"));
            sb.append("\n  业务域：").append(row.get("business_domain"));
            sb.append("；行数约：").append(row.get("total_rows"));
            String keywords = String.valueOf(row.get("keywords"));
            if (!keywords.isBlank() && !"null".equals(keywords)) {
                sb.append("；关键词：").append(keywords);
            }
            sb.append("\n");
        }
        sb.append("下一步：对候选表用 describeTable 查看列结构，确认关联字段后再写 SQL。");
        return sb.toString();
    }

    /** 大表 Top N 清单（按行数降序），用于人工校对 LLM 生成的元数据 */
    public List<Map<String, Object>> topBigTables(int limit) {
        return jdbcTemplate.queryForList(
            "SELECT database_name, table_name, table_comment, business_domain, is_big_table, "
                + "big_table_hint, total_rows FROM ai_td_table_meta "
                + "ORDER BY total_rows DESC LIMIT ?",
            limit
        );
    }

    /** 已同步的元数据条数 */
    public long count() {
        Long c = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ai_td_table_meta", Long.class);
        return c == null ? 0 : c;
    }

    /** 已有元数据且向量已生成的表键集合（"库.表"），供增量同步时跳过；
     * 缺向量的行（如手工灌入的白名单表）不算"已有"，增量同步会为它们补齐 embedding */
    public java.util.Set<String> existingKeys() {
        return new java.util.HashSet<>(jdbcTemplate.queryForList(
                "SELECT database_name || '.' || table_name FROM ai_td_table_meta WHERE embedding IS NOT NULL", String.class));
    }

    /** 缺向量的元数据行（描述/关键词等字段已有），供"仅补向量"流程使用 */
    public List<Map<String, Object>> rowsWithoutEmbedding() {
        return jdbcTemplate.queryForList(
            "SELECT database_name, table_name, table_comment, business_domain, keywords, columns_json "
                + "FROM ai_td_table_meta WHERE embedding IS NULL");
    }

    /** 仅更新向量：不覆盖描述等人工校对字段 */
    public void updateEmbedding(String database, String table, float[] embedding) {
        jdbcTemplate.update(
            "UPDATE ai_td_table_meta SET embedding = ?::vector, updated_at = CURRENT_TIMESTAMP "
                + "WHERE database_name = ? AND table_name = ?",
            embedding == null ? null : toPgVector(embedding), database, table);
    }

    /* ==================== 表级白名单（对 AI 开放的表） ==================== */

    /** 白名单缓存刷新间隔：管理员在 PG 改标志后最多 60 秒生效，无需重启 */
    private static final long WHITELIST_TTL_MS = 60_000L;

    /** 白名单缓存（"库.表"小写键集合）与装载时间，volatile 保证跨线程可见 */
    private volatile java.util.Set<String> whitelistCache = java.util.Set.of();
    private volatile long whitelistLoadedAt;

    /**
     * 表白名单是否生效：元数据已有同步数据即生效。
     * 元数据未同步时（空表）返回 false，调用方应放行，避免整库对 AI 不可见不可查。
     */
    public boolean whitelistActive() {
        return count() > 0;
    }

    /**
     * 带缓存读取白名单"库.表"键集合（小写）。
     * 读取失败时返回 null 表示本轮放行（fail-open），不因元数据库抖动导致查询全拒。
     */
    public java.util.Set<String> whitelistedTables() {
        long now = System.currentTimeMillis();
        if (now - whitelistLoadedAt < WHITELIST_TTL_MS) {
            return whitelistCache;
        }
        synchronized (this) {
            if (System.currentTimeMillis() - whitelistLoadedAt < WHITELIST_TTL_MS) {
                return whitelistCache;
            }
            try {
                java.util.Set<String> loaded = new java.util.HashSet<>();
                for (String key : jdbcTemplate.queryForList(
                        "SELECT lower(database_name || '.' || table_name) FROM ai_td_table_meta WHERE whitelisted",
                        String.class)) {
                    loaded.add(key);
                }
                whitelistCache = loaded;
                whitelistLoadedAt = System.currentTimeMillis();
            } catch (Exception e) {
                log.warn("[TableMetaStore] 读取表白名单失败，本轮放行: {}", e.getMessage());
                return null;
            }
        }
        return whitelistCache;
    }

    /** 指定表是否在白名单内；白名单未生效或读取失败时放行（fail-open） */
    public boolean isWhitelisted(String database, String table) {
        java.util.Set<String> whitelist = whitelistedTables();
        if (whitelist == null) {
            return true;
        }
        return whitelist.contains((database + "." + table).toLowerCase());
    }
}
