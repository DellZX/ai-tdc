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
 * 元数据由管理员人工挑选维护（AI 数据库管理页），单表描述可经 LLM 生成草稿后校对保存。</p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Component
public class TableMetaStore {

    private static final Logger log = LoggerFactory.getLogger(TableMetaStore.class);

    private final JdbcTemplate jdbcTemplate;
    private final org.springframework.ai.embedding.EmbeddingModel embeddingModel;
    private final com.aitdc.service.permission.DeptGroupService deptGroupService;
    private final com.aitdc.mapper.BackendUserRoleMapper backendUserRoleMapper;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper =
        new com.fasterxml.jackson.databind.ObjectMapper();

    /** 多构造器场景需显式标记 Spring 使用的注入入口 */
    @org.springframework.beans.factory.annotation.Autowired
    public TableMetaStore(@Qualifier("aiTdcDataSource") DataSource dataSource,
                          org.springframework.ai.embedding.EmbeddingModel embeddingModel,
                          com.aitdc.service.permission.DeptGroupService deptGroupService,
                          com.aitdc.mapper.BackendUserRoleMapper backendUserRoleMapper) {
        this(new JdbcTemplate(dataSource), embeddingModel, deptGroupService, backendUserRoleMapper);
    }

    /** 包内测试构造器：注入 mock JdbcTemplate 验证 SQL 拼接与输出格式 */
    TableMetaStore(JdbcTemplate jdbcTemplate, org.springframework.ai.embedding.EmbeddingModel embeddingModel,
                   com.aitdc.service.permission.DeptGroupService deptGroupService,
                   com.aitdc.mapper.BackendUserRoleMapper backendUserRoleMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.embeddingModel = embeddingModel;
        this.deptGroupService = deptGroupService;
        this.backendUserRoleMapper = backendUserRoleMapper;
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
            // 表授权表：whitelisted 基线之外，把表增量授权给部门（grant_type=group）或角色（grant_type=role）
            jdbcTemplate.execute(
                "CREATE TABLE IF NOT EXISTS ai_td_table_grant (\n"
                    + "    id            BIGSERIAL PRIMARY KEY,\n"
                    + "    database_name VARCHAR(100) NOT NULL,\n"
                    + "    table_name    VARCHAR(200) NOT NULL,\n"
                    + "    grant_type    VARCHAR(10)  NOT NULL,\n"
                    + "    grant_id      INTEGER      NOT NULL,\n"
                    + "    created_at    TIMESTAMP DEFAULT CURRENT_TIMESTAMP,\n"
                    + "    updated_at    TIMESTAMP DEFAULT CURRENT_TIMESTAMP,\n"
                    + "    UNIQUE (database_name, table_name, grant_type, grant_id)\n"
                    + ")"
            );
            log.info("[TableMetaStore] 表元数据仓库就绪（ai_td_table_meta + ai_td_table_grant）");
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
     * 新增一张表的元数据，已存在时跳过（ON CONFLICT DO NOTHING）。
     *
     * <p>人工挑表录入路径：管理员在管理页逐张添加（全量同步已下线）。
     * embedding 先置空，入库后由 rebuildRowEmbedding 补齐。</p>
     */
    public void insertIfAbsent(String database, String table, String comment, String domain, String keywords,
                               boolean bigTable, String bigHint, String columnsJson, long totalRows, float[] embedding) {
        jdbcTemplate.update(
            "INSERT INTO ai_td_table_meta (database_name, table_name, table_comment, business_domain, "
                + "keywords, is_big_table, big_table_hint, columns_json, total_rows, embedding, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?::vector, CURRENT_TIMESTAMP) "
                + "ON CONFLICT (database_name, table_name) DO NOTHING",
            database, table, comment, domain, keywords, bigTable, bigHint, columnsJson, totalRows,
            embedding == null ? null : toPgVector(embedding)
        );
    }

    /**
     * 按问题语义检索最相关的 N 张表（问题文本内部转 embedding），返回给模型的紧凑文本。
     * 按当前用户可见表过滤；userId 为 null 时退化为仅基线白名单。
     */
    public String searchAsText(String query, int topK, Integer userId) {
        return searchAsText(embeddingModel.embed(query), topK, userId);
    }

    /**
     * 按问题语义检索最相关的 N 张表，返回给模型的紧凑文本（按当前用户可见表过滤）。
     *
     * <p>两次查询：①原样 topK 向量检索；②按命中业务域聚合同域其他表清单。
     * 输出对每张候选表附带「查询约束」（不再只大表）与「同域提示」，
     * 定性的同族首选/禁用规则引导模型读全局技能「TDC数据查询图谱」。</p>
     */
    public String searchAsText(float[] queryEmbedding, int topK, Integer userId) {
        String qv = toPgVector(queryEmbedding);
        Object[] visibility = visibleKeysCondition(userId);
        // 参数按 SQL 文本占位符顺序排列：SELECT 的 ?::vector 在 WHERE 可见性 IN(...) 之前，不能错位
        List<Object> params = new ArrayList<>();
        params.add(qv);
        params.addAll(java.util.Arrays.asList((Object[]) visibility[1]));
        params.add(qv);
        params.add(topK);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            "SELECT database_name, table_name, table_comment, business_domain, keywords, "
                + "is_big_table, big_table_hint, total_rows, "
                + "(embedding::vector <=> ?::vector) AS distance "
                + "FROM ai_td_table_meta WHERE embedding IS NOT NULL AND " + visibility[0]
                + " ORDER BY embedding::vector <=> ?::vector LIMIT ?",
            params.toArray()
        );

        if (rows.isEmpty()) {
            return "元数据库为空，或当前用户可见范围内没有相关表（可见表以 searchTables 命中为准，"
                    + "检索不到的表视为无权限）。请先确认业务问题，或向管理员申请表授权。";
        }

        // 查询2：命中域的同域表清单（复用同一批可见性过滤），排除已在 topK 结果内的表
        Map<String, List<String>> sameDomainTables = loadSameDomainTables(rows, visibility);

        StringBuilder sb = new StringBuilder("与问题最相关的 ").append(rows.size()).append(" 张表：\n");
        for (Map<String, Object> row : rows) {
            sb.append("- ").append(row.get("database_name")).append(".").append(row.get("table_name"));
            sb.append("\n  用途：").append(row.get("table_comment"));
            sb.append("\n  业务域：").append(row.get("business_domain"));
            sb.append("；行数约：").append(row.get("total_rows"));
            String keywords = String.valueOf(row.get("keywords"));
            if (!keywords.isBlank() && !"null".equals(keywords)) {
                sb.append("；关键词：").append(keywords);
            }
            // 查询约束对所有表输出（不再只大表），小表提示为空时跳过
            String hint = String.valueOf(row.get("big_table_hint"));
            if (!hint.isBlank() && !"null".equals(hint)) {
                sb.append("\n  查询约束：").append(hint);
            }
            appendSameDomainHint(sb, String.valueOf(row.get("business_domain")), sameDomainTables);
            sb.append("\n");
        }
        sb.append("下一步：对候选表用 describeTable 查看列结构，确认关联字段后再写 SQL。")
          .append("同域多表无法判断该用哪张时，先调用 readSkill 读技能「TDC数据查询图谱」")
          .append("的同族选表规则，禁止随机选一张。");
        return sb.toString();
    }

    /** 查询2：按 topK 命中的业务域聚合同域其他表（排除候选表本身），返回 域 → 表全名列表（复用可见性过滤） */
    private Map<String, List<String>> loadSameDomainTables(List<Map<String, Object>> topRows, Object[] visibility) {
        List<String> domains = topRows.stream()
            .map(r -> String.valueOf(r.get("business_domain")))
            .filter(d -> !d.isBlank() && !"null".equals(d))
            .distinct()
            .toList();
        if (domains.isEmpty()) {
            return Map.of();
        }
        String placeholders = String.join(",", java.util.Collections.nCopies(domains.size(), "?"));
        List<Object> params = new ArrayList<>(java.util.Arrays.asList((Object[]) visibility[1]));
        params.addAll(domains);
        List<Map<String, Object>> sameRows = jdbcTemplate.queryForList(
            "SELECT database_name, table_name, business_domain FROM ai_td_table_meta "
                + "WHERE embedding IS NOT NULL AND " + visibility[0]
                + " AND business_domain IN (" + placeholders + ")",
            params.toArray());
        // 候选表全名集合, 同域清单中剔除避免重复罗列
        java.util.Set<String> candidateKeys = topRows.stream()
            .map(r -> String.valueOf(r.get("database_name")) + "." + String.valueOf(r.get("table_name")))
            .collect(java.util.stream.Collectors.toSet());

        Map<String, List<String>> grouped = new java.util.LinkedHashMap<>();
        for (Map<String, Object> row : sameRows) {
            String key = String.valueOf(row.get("database_name")) + "." + String.valueOf(row.get("table_name"));
            if (candidateKeys.contains(key)) {
                continue;
            }
            grouped.computeIfAbsent(String.valueOf(row.get("business_domain")), k -> new ArrayList<>())
                .add(key);
        }
        return grouped;
    }

    /** 追加同域提示行: 同域存在其他表时提示口径风险并引导读全局技能 */
    private static void appendSameDomainHint(StringBuilder sb, String domain,
                                             Map<String, List<String>> sameDomainTables) {
        List<String> others = sameDomainTables.get(domain);
        if (others == null || others.isEmpty()) {
            return;
        }
        sb.append("\n  同域提示：").append(domain).append("域另有").append(others.size())
          .append("张同类表（").append(String.join("/", others))
          .append("）。跨表对比必须确认口径一致，同族首选表与禁用规则见技能「TDC数据查询图谱」");
    }

    /** 已同步的元数据条数 */
    public long count() {
        Long c = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ai_td_table_meta", Long.class);
        return c == null ? 0 : c;
    }

    /** 仅更新向量：不覆盖描述等人工校对字段 */
    public void updateEmbedding(String database, String table, float[] embedding) {
        jdbcTemplate.update(
            "UPDATE ai_td_table_meta SET embedding = ?::vector, updated_at = CURRENT_TIMESTAMP "
                + "WHERE database_name = ? AND table_name = ?",
            embedding == null ? null : toPgVector(embedding), database, table);
    }

    /* ==================== 管理端（P1）：分页/详情/保存/重建/同域 ==================== */

    /**
     * embedding 输入文本：表名 + 描述 + 业务域 + 关键词 + 前 20 个列名（控制长度）。
     *
     * <p>原为 SyncService 私有方法，下沉到 Store 公开，供同步、预览、单表重建三处共用，
     * 消除两处拼接逻辑漂移。</p>
     */
    public String buildEmbeddingText(String database, String table, String comment,
                                     String domain, String keywords, String columnsJson) {
        String columnNames = columnsJson;
        try {
            com.fasterxml.jackson.databind.JsonNode cols = objectMapper.readTree(columnsJson);
            StringBuilder sb = new StringBuilder();
            int limit = Math.min(20, cols.size());
            for (int i = 0; i < limit; i++) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(cols.get(i).path("name").asText());
            }
            columnNames = sb.toString();
        } catch (Exception ignored) {
            // JSON 解析失败时直接用原始串，不影响入库
        }
        return database + "." + table + " " + comment + " " + domain + " " + keywords + " 列: " + columnNames;
    }

    /**
     * 管理列表分页查询。
     *
     * @return {rows: 行列表(含 has_embedding), total: 过滤后总条数}
     */
    public Map<String, Object> pageMeta(String tableName, String keyword, String database, String domain,
                                        Boolean whitelisted, int pageNum, int pageSize) {
        // 动态条件收进列表，空条件时不拼 WHERE（禁止 1=1 写法）
        List<String> conditions = new ArrayList<>();
        List<Object> params = new ArrayList<>();
        if (tableName != null && !tableName.isBlank()) {
            conditions.add("table_name ILIKE ?");
            params.add("%" + tableName.trim() + "%");
        }
        if (keyword != null && !keyword.isBlank()) {
            conditions.add("(table_name ILIKE ? OR table_comment ILIKE ? OR keywords ILIKE ?)");
            String like = "%" + keyword.trim() + "%";
            params.add(like);
            params.add(like);
            params.add(like);
        }
        if (database != null && !database.isBlank()) {
            conditions.add("database_name = ?");
            params.add(database.trim());
        }
        if (domain != null && !domain.isBlank()) {
            conditions.add("business_domain = ?");
            params.add(domain.trim());
        }
        if (whitelisted != null) {
            conditions.add("whitelisted = ?");
            params.add(whitelisted);
        }
        String where = conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions);

        Long total = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM ai_td_table_meta" + where, Long.class, params.toArray());
        // 注意：筛选参数与分页参数合并成一个数组整体传入，避免 varargs 把嵌套数组当单个参数
        List<Object> listParams = new ArrayList<>(params);
        listParams.add(pageSize);
        listParams.add((long) Math.max(pageNum - 1, 0) * pageSize);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            "SELECT database_name, table_name, table_comment, business_domain, keywords, "
                + "is_big_table, big_table_hint, total_rows, whitelisted, "
                + "to_char(updated_at, 'YYYY-MM-DD HH24:MI:SS') AS updated_at, "
                + "(embedding IS NOT NULL) AS has_embedding "
                + "FROM ai_td_table_meta" + where
                + " ORDER BY database_name, table_name LIMIT ? OFFSET ?",
            listParams.toArray());
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("rows", rows);
        result.put("total", total == null ? 0 : total);
        return result;
    }

    /** 按库+表查单行全字段（编辑回显），无则 null */
    public Map<String, Object> findByKey(String database, String table) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            "SELECT database_name, table_name, table_comment, business_domain, keywords, "
                + "is_big_table, big_table_hint, columns_json, total_rows, whitelisted, "
                + "(embedding IS NOT NULL) AS has_embedding "
                + "FROM ai_td_table_meta WHERE database_name = ? AND table_name = ?",
            database, table);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /**
     * 页面保存：只更新人工可维护字段，不动 columns_json/total_rows/embedding。
     *
     * @return 更新行数（0 = 表不存在）
     */
    public int updateMetaFields(String database, String table, String comment, String domain,
                                String keywords, String bigHint, Boolean bigTable, Boolean whitelisted) {
        return jdbcTemplate.update(
            "UPDATE ai_td_table_meta SET table_comment = ?, business_domain = ?, keywords = ?, "
                + "big_table_hint = ?, is_big_table = ?, whitelisted = ?, updated_at = CURRENT_TIMESTAMP "
                + "WHERE database_name = ? AND table_name = ?",
            comment, domain, keywords, bigHint, bigTable, whitelisted, database, table);
    }

    /** 单表白名单开关（不触碰其他字段） */
    public int updateWhitelisted(String database, String table, boolean whitelisted) {
        return jdbcTemplate.update(
            "UPDATE ai_td_table_meta SET whitelisted = ?, updated_at = CURRENT_TIMESTAMP "
                + "WHERE database_name = ? AND table_name = ?",
            whitelisted, database, table);
    }

    /**
     * 单表重建向量：读行 → buildEmbeddingText → embed → updateEmbedding。
     *
     * @return 是否成功（行不存在返回 false）
     */
    public boolean rebuildRowEmbedding(String database, String table) {
        Map<String, Object> row = jdbcTemplate.queryForList(
            "SELECT table_comment, business_domain, keywords, columns_json FROM ai_td_table_meta "
                + "WHERE database_name = ? AND table_name = ?",
            database, table).stream().findFirst().orElse(null);
        if (row == null) {
            return false;
        }
        String text = buildEmbeddingText(database, table,
            String.valueOf(row.get("table_comment")),
            String.valueOf(row.get("business_domain")),
            String.valueOf(row.get("keywords")),
            String.valueOf(row.get("columns_json")));
        updateEmbedding(database, table, embeddingModel.embed(text));
        return true;
    }

    /** 域清单：[{domain, tableCount, embeddingCount}]，按表数降序（域下拉 + 同域视图） */
    public List<Map<String, Object>> listDomains() {
        return jdbcTemplate.queryForList(
            "SELECT business_domain AS domain, COUNT(*) AS table_count, "
                + "COUNT(embedding) AS embedding_count "
                + "FROM ai_td_table_meta GROUP BY business_domain ORDER BY table_count DESC");
    }

    /** 全部表键（"库.表"），供批量重建空 keys 时取全量 */
    public List<String> listAllKeys() {
        return jdbcTemplate.queryForList(
            "SELECT database_name || '.' || table_name FROM ai_td_table_meta", String.class);
    }

    /* ==================== 表可见性（whitelisted 基线 ∪ 部门/角色授权） ==================== */

    /** 基线与授权缓存刷新间隔：管理员改库后最多 60 秒生效，无需重启 */
    private static final long WHITELIST_TTL_MS = 60_000L;

    /** 白名单基线缓存（"库.表"小写键集合）与装载时间，volatile 保证跨线程可见 */
    private volatile java.util.Set<String> whitelistCache = java.util.Set.of();
    private volatile long whitelistLoadedAt;

    /** 授权全量缓存（管理员配置量级，几十行），volatile 保证跨线程可见 */
    private volatile List<com.aitdc.model.TableGrant> grantCache = List.of();
    private volatile long grantLoadedAt;

    /**
     * 表可见性是否生效：元数据已有同步数据即生效。
     * 元数据未同步时（空表）返回 false，调用方应放行，避免整库对 AI 不可见不可查。
     */
    public boolean whitelistActive() {
        return count() > 0;
    }

    /**
     * 带缓存读取白名单基线"库.表"键集合（小写）。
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

    /** 带缓存读取授权全量（管理员配置），读取失败返回空列表（退化为仅基线可见，不放大权限） */
    private List<com.aitdc.model.TableGrant> tableGrants() {
        long now = System.currentTimeMillis();
        if (now - grantLoadedAt < WHITELIST_TTL_MS) {
            return grantCache;
        }
        synchronized (this) {
            if (System.currentTimeMillis() - grantLoadedAt < WHITELIST_TTL_MS) {
                return grantCache;
            }
            try {
                List<com.aitdc.model.TableGrant> loaded = jdbcTemplate.query(
                    "SELECT id, database_name, table_name, grant_type, grant_id, "
                        + "created_at, updated_at FROM ai_td_table_grant ORDER BY id",
                    (rs, rowNum) -> {
                        com.aitdc.model.TableGrant g = new com.aitdc.model.TableGrant();
                        g.setId(rs.getLong("id"));
                        g.setDatabaseName(rs.getString("database_name"));
                        g.setTableName(rs.getString("table_name"));
                        g.setGrantType(rs.getString("grant_type"));
                        g.setGrantId(rs.getInt("grant_id"));
                        g.setCreatedAt(rs.getTimestamp("created_at") == null ? null : rs.getTimestamp("created_at").toLocalDateTime());
                        g.setUpdatedAt(rs.getTimestamp("updated_at") == null ? null : rs.getTimestamp("updated_at").toLocalDateTime());
                        return g;
                    });
                grantCache = loaded;
                grantLoadedAt = System.currentTimeMillis();
                return loaded;
            } catch (Exception e) {
                log.warn("[TableMetaStore] 读取表授权失败，本轮退化为仅基线: {}", e.getMessage());
                return grantCache;
            }
        }
    }

    /**
     * 当前用户被授权的表键集合（小写"库.表"）：授权给所属部门链（含子孙，与部门知识库同一口径）
     * 或所绑定角色的表。用户上下文缺失/查询异常时返回空集合（仅基线可见）。
     */
    private List<String> userGrantedTableKeys(Integer userId) {
        if (userId == null) {
            return List.of();
        }
        List<Integer> deptIds;
        java.util.Set<Integer> roleIds = new java.util.HashSet<>();
        try {
            deptIds = deptGroupService.getVisibleDeptIds(userId);
            List<com.aitdc.model.BackendUserRole> links = backendUserRoleMapper.selectByUserId(userId);
            if (links != null) {
                for (com.aitdc.model.BackendUserRole link : links) {
                    if (link.getRoleId() != null) {
                        roleIds.add(link.getRoleId());
                    }
                }
            }
        } catch (Exception e) {
            log.warn("[TableMetaStore] 解析用户部门/角色失败，本轮退化为仅基线: {}", e.getMessage());
            return List.of();
        }
        if (deptIds.isEmpty() && roleIds.isEmpty()) {
            return List.of();
        }
        List<String> keys = new ArrayList<>();
        for (com.aitdc.model.TableGrant g : tableGrants()) {
            boolean hit = ("group".equals(g.getGrantType()) && g.getGrantId() != null && deptIds.contains(g.getGrantId()))
                || ("role".equals(g.getGrantType()) && g.getGrantId() != null && roleIds.contains(g.getGrantId()));
            if (hit) {
                keys.add((g.getDatabaseName() + "." + g.getTableName()).toLowerCase());
            }
        }
        return keys;
    }

    /**
     * 指定用户可见的表键集合（小写）：whitelisted 基线 ∪ 部门/角色授权命中。
     * 基线读取失败时返回 null（fail-open）；返回的集合是新拷贝，调用方可安全修改。
     */
    public java.util.Set<String> userVisibleTables(Integer userId) {
        java.util.Set<String> base = whitelistedTables();
        if (base == null) {
            return null;
        }
        List<String> granted = userGrantedTableKeys(userId);
        if (userId == null || granted.isEmpty()) {
            return base;
        }
        java.util.Set<String> visible = new java.util.HashSet<>(base);
        visible.addAll(granted);
        return visible;
    }

    /** 生成可见性 SQL 片段与参数："[基线 whitelisted OR 授权键 IN (...)]"，供向量检索与同域查询复用 */
    private Object[] visibleKeysCondition(Integer userId) {
        List<String> granted = userGrantedTableKeys(userId);
        if (granted.isEmpty()) {
            return new Object[] {"whitelisted", new Object[0]};
        }
        String placeholders = String.join(",", java.util.Collections.nCopies(granted.size(), "?"));
        String fragment = "(whitelisted OR lower(database_name || '.' || table_name) IN (" + placeholders + "))";
        return new Object[] {fragment, granted.toArray()};
    }

    /** 指定表对当前用户是否可见；基线/授权读取失败时放行（fail-open） */
    public boolean isTableVisible(Integer userId, String database, String table) {
        java.util.Set<String> visible = userVisibleTables(userId);
        if (visible == null) {
            return true;
        }
        return visible.contains((database + "." + table).toLowerCase());
    }

    /** 立即失效基线与授权缓存（管理端写库后调用，绕过 60s TTL 即时生效） */
    public void refreshWhitelistCache() {
        whitelistLoadedAt = 0;
        grantLoadedAt = 0;
    }

    /* ==================== 表授权管理（管理端） ==================== */

    /** 某张表的授权列表（grant_type/grant_id/id），授权对象名称由 Controller 层 join */
    public List<Map<String, Object>> listGrants(String database, String table) {
        return jdbcTemplate.queryForList(
            "SELECT id, database_name, table_name, grant_type, grant_id, "
                + "to_char(created_at, 'YYYY-MM-DD HH24:MI:SS') AS created_at "
                + "FROM ai_td_table_grant WHERE database_name = ? AND table_name = ? ORDER BY grant_type, grant_id",
            database, table);
    }

    /** 新增授权（幂等：重复授权不报错），返回是否新写入 */
    public boolean addGrant(String database, String table, String grantType, Integer grantId) {
        int inserted = jdbcTemplate.update(
            "INSERT INTO ai_td_table_grant (database_name, table_name, grant_type, grant_id) "
                + "VALUES (?, ?, ?, ?) ON CONFLICT (database_name, table_name, grant_type, grant_id) DO NOTHING",
            database, table, grantType, grantId);
        refreshWhitelistCache();
        return inserted > 0;
    }

    /** 删除授权，返回删除行数 */
    public int deleteGrant(Long id) {
        int deleted = jdbcTemplate.update("DELETE FROM ai_td_table_grant WHERE id = ?", id);
        refreshWhitelistCache();
        return deleted;
    }
}
