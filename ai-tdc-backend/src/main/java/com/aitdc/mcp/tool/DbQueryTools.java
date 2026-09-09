package com.aitdc.mcp.tool;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.aitdc.service.mcp.McpToolLogService;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

/**
 * 数据库直查工具（深度思考专用，ClickHouse 只读）。
 *
 * <p>配合 {@link TableExploreTools} 形成"搜表 → 学结构 → 查数据"链路：
 * 表探索工具负责定位与结构，本类只负责执行 SQL。</p>
 *
 * <p>支持跨库查询：SQL 中可用 {@code view_data.xxx} / {@code center_data.xxx}
 * 全限定表名，FROM/JOIN 处出现的库名必须在允许列表内（默认 view_data,center_data）。</p>
 *
 * <p>安全防线：
 * <ol>
 *   <li>SQL 守卫（应用层）：仅允许单条 SELECT/WITH 语句，黑名单关键词拦截写操作，
 *       无 LIMIT 时强制包一层子查询限行，库前缀白名单校验；</li>
 *   <li>执行约束：maxRows 截断 + queryTimeout 超时；</li>
 *   <li>审计：每次查询通过 {@link LocalToolSupport#run} 全量落 tool 日志表。</li>
 * </ol>
 * 数据库层兜底依赖只读账号（当前沿用 center-data 现有账号，后续替换为 AI 专用只读账号）。</p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Component
public class DbQueryTools extends LocalToolSupport {

    /** 危险语句关键词（词边界匹配，大小写不敏感）：写操作 / DDL / 运维语句全拒绝 */
    private static final Pattern FORBIDDEN_KEYWORDS = Pattern.compile(
            "\\b(INSERT|UPDATE|DELETE|DROP|ALTER|CREATE|TRUNCATE|GRANT|REVOKE|RENAME|OPTIMIZE|"
                    + "EXCHANGE|DETACH|ATTACH|KILL|SET|SYSTEM|USE|INTO|COPY)\\b",
            Pattern.CASE_INSENSITIVE);

    /** 语句必须以 SELECT 或 WITH 开头（WITH 支持 ClickHouse CTE 写法） */
    private static final Pattern SELECT_START = Pattern.compile("^(SELECT|WITH)\\b", Pattern.CASE_INSENSITIVE);

    /** 已带 LIMIT n（可带 OFFSET）的语句不再包限行子查询 */
    private static final Pattern HAS_LIMIT = Pattern.compile("\\bLIMIT\\s+\\d+", Pattern.CASE_INSENSITIVE);

    /** FROM/JOIN 后的库前缀表名：捕获组 1 为库名，用于跨库白名单校验 */
    private static final Pattern DB_QUALIFIED_TABLE = Pattern.compile(
            "\\b(FROM|JOIN)\\s+([a-zA-Z_][a-zA-Z0-9_]*)\\s*\\.",
            Pattern.CASE_INSENSITIVE);

    private final String url;
    private final String username;
    private final String password;
    private final int maxRows;
    private final int timeoutSeconds;
    private final List<String> allowedDatabases;

    /** 独立连接池：不与主数据源耦合，懒加载，配置错误不影响其他工具 */
    private volatile HikariDataSource dataSource;

    public DbQueryTools(McpToolLogService mcpToolLogService,
                        @Value("${ai.tdc.dbquery.url:}") String url,
                        @Value("${ai.tdc.dbquery.username:}") String username,
                        @Value("${ai.tdc.dbquery.password:}") String password,
                        @Value("${ai.tdc.dbquery.max-rows:200}") int maxRows,
                        @Value("${ai.tdc.dbquery.timeout-seconds:30}") int timeoutSeconds,
                        @Value("${ai.tdc.dbquery.allowed-databases:view_data,center_data}")
                        String allowedDatabases) {
        super(mcpToolLogService);
        this.url = url;
        this.username = username;
        this.password = password;
        this.maxRows = maxRows;
        this.timeoutSeconds = timeoutSeconds;
        this.allowedDatabases = List.of(allowedDatabases.split("\\s*,\\s*"));
    }

    @Tool(description = "在 ClickHouse 上执行只读 SELECT 查询（深度思考模式专用）。"
            + "可用库：view_data（播放日志/榜单/粉丝/演出/抖音监控等）、center_data（DMH 版权结算/歌曲清单/专辑等），"
            + "跨库用全限定表名，如 SELECT ... FROM center_data.dmh_taihe_track_list。"
            + "要求：先用 searchTables 定位相关表、describeTable 了解列结构后再写 SQL；"
            + "只支持单条 SELECT/WITH 语句，写操作会被拒绝；返回行数有上限（超限自动截断）。"
            + "聚合查询尽量写 GROUP BY 控制返回规模，避免 SELECT * 大表全量拉取。"
            + "参数：sql（完整 SELECT 语句）。")
    public String queryDb(@ToolParam(description = "完整的 SELECT 查询语句，ClickHouse 方言，可跨库用 库名.表名") String sql) {
        return run("queryDb", "sql=" + sql, () -> {
            String guarded = guardSql(sql);
            JdbcTemplate template = jdbcTemplate();
            template.setMaxRows(maxRows);
            template.setQueryTimeout(timeoutSeconds);

            long start = System.currentTimeMillis();
            List<Map<String, Object>> rows = template.queryForList(guarded);
            long cost = System.currentTimeMillis() - start;

            if (rows.isEmpty()) {
                return "查询成功，无匹配数据（耗时 " + cost + "ms）。若结果不符合预期，请检查过滤条件与时间范围。";
            }

            // 紧凑文本输出：首行列名，后续每行取值，控制上下文 token
            StringBuilder sb = new StringBuilder("查询成功，返回 ").append(rows.size())
                    .append(" 行（耗时 ").append(cost).append("ms）：\n");
            sb.append(String.join(" | ", rows.get(0).keySet())).append("\n");
            for (Map<String, Object> row : rows) {
                StringBuilder line = new StringBuilder();
                for (Object value : row.values()) {
                    line.append(formatValue(value)).append(" | ");
                }
                sb.append(line.substring(0, line.length() - 3)).append("\n");
            }
            return sb.toString();
        });
    }

    /**
     * 值格式化：数组/集合转逗号分隔可读文本，NULL 保留语义，其余 toString。
     * ClickHouse Array 类型经 JDBC 映射为 String[]，直接 toString 会输出 [Ljava.lang.String;@xxx。
     */
    private String formatValue(Object value) {
        if (value == null) {
            return "NULL";
        }
        if (value instanceof Object[] arr) {
            return java.util.Arrays.stream(arr).map(v -> v == null ? "" : String.valueOf(v))
                    .collect(java.util.stream.Collectors.joining(", ", "[", "]"));
        }
        if (value instanceof java.util.Collection<?> coll) {
            return coll.stream().map(v -> v == null ? "" : String.valueOf(v))
                    .collect(java.util.stream.Collectors.joining(", ", "[", "]"));
        }
        return value.toString();
    }

    /**
     * 解析并校验库名：空则返回 JDBC URL 中的默认库；非空必须在允许列表内。
     * 供表探索工具（listDbTables/describeTable）复用。
     */
    public String resolveDatabase(String database) {
        if (database == null || database.isBlank()) {
            // 从 JDBC URL 提取默认库名（jdbc:clickhouse://host:port/<db>）
            int idx = url.lastIndexOf('/');
            String db = idx >= 0 ? url.substring(idx + 1) : "";
            return db.isBlank() ? allowedDatabases.get(0) : db;
        }
        if (!allowedDatabases.contains(database)) {
            throw new IllegalArgumentException(
                    "不支持的库 '" + database + "'，可选：" + String.join(" / ", allowedDatabases));
        }
        return database;
    }

    /** 连接池访问器：供表探索工具查询 system.tables / system.columns 复用 */
    public JdbcTemplate jdbcTemplate() {
        if (url == null || url.isBlank()) {
            throw new IllegalStateException("ClickHouse 连接未配置（ai.tdc.dbquery.url），数据库直查不可用");
        }

        if (dataSource == null) {
            synchronized (this) {
                if (dataSource == null) {
                    HikariConfig config = new HikariConfig();
                    config.setJdbcUrl(url);
                    config.setUsername(username);
                    config.setPassword(password);
                    config.setMaximumPoolSize(4);
                    config.setMinimumIdle(0);
                    config.setIdleTimeout(600000);
                    config.setConnectionTimeout(10000);
                    config.setPoolName("ai-tdc-dbquery");
                    try {
                        dataSource = new HikariDataSource(config);
                    } catch (Exception e) {
                        throw new IllegalStateException("ClickHouse 连接池初始化失败：" + e.getMessage(), e);
                    }
                }
            }
        }
        return new JdbcTemplate(dataSource);
    }

    /**
     * SQL 守卫：只放行单条只读 SELECT。
     *
     * <p>规则：去掉尾部分号后不允许再出现分号（防多语句）；必须 SELECT/WITH 开头；
     * 黑名单关键词拦截写操作；FROM/JOIN 处的库前缀必须在白名单内；无 LIMIT 时包一层子查询强制限行。</p>
     */
    private String guardSql(String sql) {
        if (sql == null || sql.isBlank()) {
            throw new IllegalArgumentException("SQL 不能为空");
        }

        String trimmed = sql.trim();
        // 去掉结尾分号后若仍有分号，说明是多语句（ClickHouse 允许 ; 分隔批量执行），拒绝
        if (trimmed.endsWith(";")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1).trim();
        }
        if (trimmed.contains(";")) {
            throw new IllegalArgumentException("仅允许单条 SELECT 语句，禁止多语句执行");
        }
        if (!SELECT_START.matcher(trimmed).find()) {
            throw new IllegalArgumentException("仅允许 SELECT 或 WITH 开头的只读查询");
        }
        if (FORBIDDEN_KEYWORDS.matcher(trimmed).find()) {
            throw new IllegalArgumentException("查询中包含不允许的写操作/运维关键词，仅支持只读 SELECT");
        }
        if (sql.length() > 4000) {
            throw new IllegalArgumentException("SQL 长度超过 4000 字符上限");
        }

        // 跨库白名单校验：FROM/JOIN 后的 db.table 前缀，db 必须在允许列表（如 center_data.dmh_xxx）
        Matcher m = DB_QUALIFIED_TABLE.matcher(trimmed);
        while (m.find()) {
            String db = m.group(2);
            if (!allowedDatabases.contains(db)) {
                throw new IllegalArgumentException(
                        "SQL 中引用了未授权的库 '" + db + "'，仅允许：" + String.join(" / ", allowedDatabases));
            }
        }

        // 已带 LIMIT 则原样执行；否则包子查询限行（子查询方式对 UNION/ORDER BY 场景最稳）
        if (HAS_LIMIT.matcher(trimmed).find()) {
            return trimmed;
        }
        return "SELECT * FROM (" + trimmed + ") AS _guarded LIMIT " + maxRows;
    }
}
