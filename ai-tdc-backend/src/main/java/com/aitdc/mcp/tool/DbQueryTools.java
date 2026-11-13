package com.aitdc.mcp.tool;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.aitdc.context.AuthContextHolder;
import com.aitdc.util.SqlIdentifierFixer;
import com.clickhouse.jdbc.ClickHouseDataSource;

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
 *   <li>表级授权：FROM/JOIN 引用的物理表必须在当前用户可见范围内
 *       （whitelisted 基线 ∪ 部门/角色授权，60 秒缓存；可用 ai.tdc.dbquery.table-whitelist-enabled 关闭），
 *       表探索工具（searchTables/listDbTables/describeTable）同一套可见性口径；</li>
 *   <li>执行约束：maxRows 强制 LIMIT 截断（不下发驱动 setting，见 {@link #executeQuery}）；
 *       执行超时由 ClickHouse 只读账号 profile 端的 max_execution_time 承担；</li>
 *   <li>审计：每次查询由 ToolCallbackEventWrapper 统一落 tool 日志表，白名单拒绝可追溯。</li>
 * </ol>
 * 数据库层兜底依赖 AI 专用只读账号 centerdata_r（readonly=1）。</p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Component
public class DbQueryTools {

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

    /** FROM/JOIN 后的表引用：捕获组 2 为可选库前缀、捕获组 3 为表名，兼容反引号包裹（表级白名单校验用） */
    private static final Pattern TABLE_REF = Pattern.compile(
            "\\b(FROM|JOIN)\\s+`?(?:([a-zA-Z_][a-zA-Z0-9_]*)`?\\s*\\.\\s*)?`?([a-zA-Z_][a-zA-Z0-9_]*)`?",
            Pattern.CASE_INSENSITIVE);

    /** CTE 别名定义（WITH a AS (...)、, b AS (...)）：表级校验时需排除，别名不是物理表 */
    private static final Pattern CTE_ALIAS = Pattern.compile(
            "\\b([a-zA-Z_][a-zA-Z0-9_]*)\\s+AS\\s*\\(", Pattern.CASE_INSENSITIVE);

    /** 字符串字面量（含 '' 转义）：表名解析前先抹掉，避免 SQL 字符串里的内容被误识别为表 */
    private static final Pattern STRING_LITERAL = Pattern.compile("'(?:[^']|'')*'");

    private final String url;
    private final String username;
    private final String password;

    /** 独立实例配置（showstart2 库单独部署），url 为空表示未启用 */
    private final String showstart2Url;
    private final String showstart2Username;
    private final String showstart2Password;

    private final int maxRows;
    private final List<String> allowedDatabases;

    /** showstart2 库名：唯一部署在独立实例上的库，SQL 路由的分流标识 */
    private static final String SHOWSTART2_DB = "showstart2";

    /** 表级授权开关：开启后仅允许查询当前用户可见的表（whitelisted 基线 ∪ 部门/角色授权） */
    private final boolean tableWhitelistEnabled;

    /** 表元数据仓库：提供用户可见表集合（60 秒缓存） */
    private final com.aitdc.rag.TableMetaStore tableMetaStore;

    /** 主实例数据源：不与主数据源耦合，懒加载。用驱动自带 ClickHouseDataSource 而非 HikariCP，
     * 因 Hikari 建连时无条件调 setReadOnly()，驱动实现会改会话设置，被只读账号（readonly profile）拒绝导致连接池初始化失败 */
    private volatile ClickHouseDataSource dataSource;

    /** showstart2 实例数据源：懒加载，同上不用 HikariCP */
    private volatile ClickHouseDataSource showstart2DataSource;

    public DbQueryTools(@Value("${ai.tdc.dbquery.url:}") String url,
                        @Value("${ai.tdc.dbquery.username:}") String username,
                        @Value("${ai.tdc.dbquery.password:}") String password,
                        @Value("${ai.tdc.dbquery.showstart2.url:}") String showstart2Url,
                        @Value("${ai.tdc.dbquery.showstart2.username:}") String showstart2Username,
                        @Value("${ai.tdc.dbquery.showstart2.password:}") String showstart2Password,
                        @Value("${ai.tdc.dbquery.max-rows:200}") int maxRows,
                        @Value("${ai.tdc.dbquery.allowed-databases:view_data,center_data}")
                        String allowedDatabases,
                        @Value("${ai.tdc.dbquery.table-whitelist-enabled:true}") boolean tableWhitelistEnabled,
                        com.aitdc.rag.TableMetaStore tableMetaStore) {
        this.url = url;
        this.username = username;
        this.password = password;
        this.showstart2Url = showstart2Url;
        this.showstart2Username = showstart2Username;
        this.showstart2Password = showstart2Password;
        this.maxRows = maxRows;
        this.allowedDatabases = List.of(allowedDatabases.split("\\s*,\\s*"));
        this.tableWhitelistEnabled = tableWhitelistEnabled;
        this.tableMetaStore = tableMetaStore;
    }

    @Tool(description = "在 ClickHouse 上执行只读 SELECT 查询（深度思考模式专用）。"
            + "仅允许查询对 AI 开放的白名单表，可用 searchTables 检索或 listDbTables 查看开放清单；"
            + "若 SQL 中引用了未开放的表会被拒绝，此时应换用已开放的表，不要变造表名硬凑。"
            + "可用库（center-data 后端在用的全部库）：view_data（播放日志/榜单/粉丝/演出/抖音监控等）、"
            + "center_data（DMH 版权结算/歌曲清单等）、showstart2（秀动演出 BI：活动热度/搜索/埋点日志）、"
            + "showstart_data 与 activitycenter / usercenter / ordercenter（秀动演出业务）、"
            + "online（推送数据）、short_url（短链日志），"
            + "跨库用全限定表名，如 SELECT ... FROM center_data.dmh_taihe_track_list。"
            + "注意：showstart2 库部署在独立实例上，与其余库无法同句 JOIN，"
            + "需要两个库的数据时拆成两步查询（先查一个库拿中间结果再查另一个）。"
            + "要求：先用 searchTables 定位相关表、describeTable 了解列结构后再写 SQL；"
            + "只支持单条 SELECT/WITH 语句，写操作会被拒绝；返回行数有上限（超限自动截断）。"
            + "聚合查询尽量写 GROUP BY 控制返回规模，避免 SELECT * 大表全量拉取。"
            + "过滤聚合结果（如日变化量>X、涨幅排名）必须用子查询：内层 GROUP BY 聚合计算，外层 WHERE 过滤聚合列；"
            + "聚合函数禁止出现在 WHERE 中，也禁止嵌套聚合（否则 Code 184 报错）。"
            + "参数：sql（完整 SELECT 语句）。")
    public String queryDb(@ToolParam(description = "完整的 SELECT 查询语句，ClickHouse 方言，可跨库用 库名.表名") String sql) {
        // 按库前缀路由实例：showstart2 库在独立实例，AI 无感知
        JdbcTemplate template = routeTemplate(sql);
        String guarded = guardSql(sql, defaultDbOf(sql), AuthContextHolder.getUserId());

        long start = System.currentTimeMillis();
        List<Map<String, Object>> rows = executeQuery(template, guarded);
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
    }

    /**
     * 执行查询，并把服务端真实错误透出。
     *
     * <p>此处刻意不下发任何驱动 setting：clickhouse-jdbc 会把 {@code setQueryTimeout} /
     * {@code setMaxRows} 转成 {@code max_execution_time} / {@code max_result_rows} 查询级
     * setting，而只读账号（readonly=1）禁止修改任何 setting，服务端会以
     * "Code: 164 ... Cannot modify 'xxx' setting in readonly mode" 拒绝整条查询，
     * 导致 queryDb 100% 失败。行数上限由 {@link #guardSql} 强制 LIMIT 保证，
     * 执行超时交由 ClickHouse 账号 profile 端配置（应用侧无法在不违反只读限制的前提下下发）。</p>
     *
     * <p>驱动按 SQLState 把服务端异常统一映射成 {@code BadSqlGrammarException}
     * （对外只显示 "bad SQL grammar"），真实原因在 rootCause，如
     * {@code Code 47 UNKNOWN_IDENTIFIER}（模型写错字段）、{@code Code 164 READONLY}（账号限制）。
     * 不透出会让模型误判为语法错误而反复改写 SQL。</p>
     */
    private List<Map<String, Object>> executeQuery(JdbcTemplate template, String guardedSql) {
        try {
            return template.queryForList(guardedSql);
        } catch (DataAccessException e) {
            // 兜底自愈：存量坏 SQL 裸写中文标识符（Code: 62 SYNTAX_ERROR）时补反引号重试一次，
            // 重写前后无差异或重试仍失败则按原始错误抛出
            if (isChineseSyntaxError(e)) {
                String repaired = SqlIdentifierFixer.quoteChineseIdentifiers(guardedSql);
                if (!repaired.equals(guardedSql)) {
                    try {
                        return template.queryForList(repaired);
                    } catch (DataAccessException retryEx) {
                        throw new IllegalStateException("ClickHouse 执行失败：" + withFixHint(retryEx), retryEx);
                    }
                }
            }
            throw new IllegalStateException("ClickHouse 执行失败：" + withFixHint(e), e);
        }
    }

    /**
     * 高频执行错误附加修法指导：Code 184 ILLEGAL_AGGREGATION（聚合函数嵌套聚合/出现在 WHERE）
     * 是模型最高频的反复盲试错误——原始报错只有异常名不带修法，模型会换花样重试十几次
     * （实测单轮 24 次同错耗尽调用上限导致任务截断），附上正确模式后模型一次即可自修。
     */
    private String withFixHint(DataAccessException e) {
        String msg = rootCauseMessage(e);
        if (!msg.contains("ILLEGAL_AGGREGATION")) {
            return msg;
        }
        return msg
                + "\n【修正方法】聚合函数（sum/max/any/sumIf 等）不能出现在 WHERE 中，也不能嵌套在另一个聚合函数内部。"
                + "过滤聚合结果（如日变化量>X、占比>X）必须用子查询：内层 GROUP BY 完成聚合与差值计算，外层再过滤聚合列。示例："
                + "SELECT * FROM (SELECT artist_name, sum(play_cnt) AS today_cnt, "
                + "sumIf(play_cnt, use_date = '2026-11-11') - sumIf(play_cnt, use_date = '2026-11-10') AS delta "
                + "FROM 表名 GROUP BY artist_name) WHERE delta > 10000。"
                + "请直接按子查询模式改写 SQL，不要在单层查询里对聚合值做 WHERE 过滤。";
    }

    /** 是否为中文标识符导致的语法错误（SYNTAX_ERROR 且错误消息含 CJK token，与裸中文特征吻合） */
    private boolean isChineseSyntaxError(DataAccessException e) {
        String msg = rootCauseMessage(e);
        return msg.contains("SYNTAX_ERROR") && SqlIdentifierFixer.containsChinese(msg);
    }

    /** 取最深层异常信息（ClickHouse 的 DB::Exception 位于 rootCause），过长时截断避免污染模型上下文 */
    private String rootCauseMessage(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String message = root.getMessage() == null ? root.getClass().getSimpleName() : root.getMessage();
        return message.length() > 500 ? message.substring(0, 500) + "..." : message;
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
            return defaultDbOf("");
        }
        return resolveDbName(database);
    }

    /** 库名白名单校验（已带前缀时调用） */
    private String resolveDbName(String database) {
        if (!allowedDatabases.contains(database)) {
            throw new IllegalArgumentException(
                    "不支持的库 '" + database + "'，可选：" + String.join(" / ", allowedDatabases));
        }
        return database;
    }

    /** 连接访问器：按库名路由（showstart2 → 独立实例，其余 → 主实例），供表探索工具/元数据管道复用 */
    public JdbcTemplate jdbcFor(String database) {
        return SHOWSTART2_DB.equals(database) ? showstart2JdbcTemplate() : jdbcTemplate();
    }

    /** SQL 路由：按 FROM/JOIN 的库前缀分流实例，禁止一条 SQL 跨实例 JOIN */
    private JdbcTemplate routeTemplate(String sql) {
        java.util.Set<String> dbs = new java.util.HashSet<>();
        Matcher m = DB_QUALIFIED_TABLE.matcher(sql);
        while (m.find()) {
            dbs.add(m.group(2));
        }
        // 无库前缀的表按主实例默认库处理
        boolean hasShowstart2 = dbs.contains(SHOWSTART2_DB);
        boolean hasMain = dbs.stream().anyMatch(d -> !SHOWSTART2_DB.equals(d));
        if (hasShowstart2 && hasMain) {
            throw new IllegalArgumentException("SQL 同时引用了 showstart2 与其他库：showstart2 部署在独立 ClickHouse 实例上，"
                    + "无法同句 JOIN。请拆成两步查询（先查一个库拿中间结果，再查另一个库）");
        }
        return hasShowstart2 ? showstart2JdbcTemplate() : jdbcTemplate();
    }

    /** SQL 的默认库（无库前缀表名的归属）：引用了 showstart2 则默认 showstart2，否则主实例默认库 */
    private String defaultDbOf(String sql) {
        Matcher m = DB_QUALIFIED_TABLE.matcher(sql == null ? "" : sql);
        while (m.find()) {
            if (SHOWSTART2_DB.equals(m.group(2))) {
                return SHOWSTART2_DB;
            }
        }
        // 从 JDBC URL 提取主实例默认库名（jdbc:clickhouse://host:port/<db>）
        int idx = url.lastIndexOf('/');
        String db = idx >= 0 ? url.substring(idx + 1) : "";
        return db.isBlank() ? allowedDatabases.get(0) : db;
    }

    /** 连接池访问器：供表探索工具查询 system.tables / system.columns 复用 */
    public JdbcTemplate jdbcTemplate() {
        if (url == null || url.isBlank()) {
            throw new IllegalStateException("ClickHouse 连接未配置（ai.tdc.dbquery.url），数据库直查不可用");
        }

        if (dataSource == null) {
            synchronized (this) {
                if (dataSource == null) {
                    dataSource = createDataSource(url, username, password, "主实例");
                }
            }
        }
        return new JdbcTemplate(dataSource);
    }

    /** showstart2 独立实例连接（懒加载），未配置时明确报错 */
    private JdbcTemplate showstart2JdbcTemplate() {
        if (showstart2Url == null || showstart2Url.isBlank()) {
            throw new IllegalStateException("showstart2 独立实例未配置（ai.tdc.dbquery.showstart2.url），该库暂不可查");
        }

        if (showstart2DataSource == null) {
            synchronized (this) {
                if (showstart2DataSource == null) {
                    showstart2DataSource = createDataSource(showstart2Url, showstart2Username, showstart2Password, "showstart2 实例");
                }
            }
        }
        return new JdbcTemplate(showstart2DataSource);
    }

    /** 创建 ClickHouse 数据源：驱动自带 DataSource，不用 HikariCP（见类注释只读账号说明） */
    private ClickHouseDataSource createDataSource(String jdbcUrl, String user, String pass, String name) {
        java.util.Properties props = new java.util.Properties();
        props.setProperty("user", user);
        props.setProperty("password", pass);
        // classpath 未引入 httpclient5 时，驱动默认连接工厂 APACHE_HTTP_CLIENT（http_connection_provider 选项）
        // 每次建连都抛 NoClassDefFoundError 再 fallback 到 HTTP_URL_CONNECTION（每次查询白炸一次），
        // 显式指定 HTTP_URL_CONNECTION 跳过失败尝试；升级依赖不可行（Spring Boot 4 需 httpclient5 5.4+ API，驱动只兼容旧版）
        props.setProperty("http_connection_provider", "HTTP_URL_CONNECTION");
        try {
            return new ClickHouseDataSource(jdbcUrl, props);
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException(name + "数据源创建失败（检查 url/账号配置）：" + e.getMessage(), e);
        }
    }

    /**
     * 看板卡片 SQL 保存校验：复用 queryDb 同一套守卫（单条 SELECT / 写操作黑名单 /
     * 库白名单 / 表可见性按 userId 实时校验 / 长度上限），仅静态校验不执行。
     *
     * <p>通过返回守卫后的 SQL（调用方仅用于探测，不落库）；不通过抛
     * {@link IllegalArgumentException}，消息可直接透给 AI 提案链路修正后重试。</p>
     */
    public String validateWidgetSql(String sql, Integer userId) {
        return guardSql(sql, defaultDbOf(sql), userId);
    }

    /**
     * 看板卡片 SQL 执行：守卫（表可见性按 userId 实时校验，分享场景传创建者 id
     * 即按创建者身份执行）+ 执行，返回结构化行。
     *
     * <p>与 {@link #queryDb} 的差异：不入参格式化为文本（看板需要 columns/rows
     * 结构）；userId 由看板执行层显式指定而非取当前登录人（数据执行身份解耦）。</p>
     */
    public List<Map<String, Object>> executeWidgetQuery(String sql, Integer userId) {
        String guarded = guardSql(sql, defaultDbOf(sql), userId);
        return executeQuery(routeTemplate(guarded), guarded);
    }

    /**
     * SQL 守卫：只放行单条只读 SELECT。
     *
     * <p>规则：去掉尾部分号后不允许再出现分号（防多语句）；必须 SELECT/WITH 开头；
     * 黑名单关键词拦截写操作；FROM/JOIN 处的库前缀必须在白名单内；无 LIMIT 时包一层子查询强制限行。
     * defaultDb 为无库前缀表名的归属库（随实例路由变化）。
     * userId 为当前用户（表可见性按"whitelisted 基线 ∪ 部门/角色授权"校验）。</p>
     */
    private String guardSql(String sql, String defaultDb, Integer userId) {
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
            resolveDbName(m.group(2));
        }

        // 表可见性校验：FROM/JOIN 引用的所有物理表必须在当前用户可见清单内
        // （whitelisted 基线 ∪ 部门/角色授权；覆盖无库前缀/反引号包裹/子查询内的表；CTE 别名不是物理表，先收集再排除）
        if (tableWhitelistEnabled && tableMetaStore.whitelistActive()) {
            java.util.Set<String> cteNames = extractCteNames(trimmed);
            for (String[] ref : extractTableRefs(trimmed)) {
                String table = ref[1];
                if (cteNames.contains(table.toLowerCase())) {
                    continue;
                }
                String db = ref[0] == null ? defaultDb : resolveDbName(ref[0]);
                if (!tableMetaStore.isTableVisible(userId, db, table)) {
                    throw new IllegalArgumentException("表 " + db + "." + table
                            + " 不在你当前的授权范围内，禁止查询。"
                            + "请用 searchTables/listDbTables 重新选择已授权的表，不要变造表名硬凑；"
                            + "如确认业务上需要该表，请告知用户向管理员申请表授权。");
                }
            }
        }

        // 已带 LIMIT 则原样执行；否则包子查询限行（子查询方式对 UNION/ORDER BY 场景最稳）
        if (HAS_LIMIT.matcher(trimmed).find()) {
            return trimmed;
        }
        return "SELECT * FROM (" + trimmed + ") AS _guarded LIMIT " + maxRows;
    }

    /**
     * 提取 SQL 中 FROM/JOIN 引用的表（[可选库前缀, 表名]）。
     * 先抹掉字符串字面量再匹配，避免 SQL 字符串常量里的内容被误识别为表。
     * 包级可见，便于单元测试。
     */
    static List<String[]> extractTableRefs(String sql) {
        String stripped = STRING_LITERAL.matcher(sql).replaceAll("''");
        List<String[]> refs = new java.util.ArrayList<>();
        Matcher m = TABLE_REF.matcher(stripped);
        while (m.find()) {
            refs.add(new String[] {m.group(2), m.group(3)});
        }
        return refs;
    }

    /**
     * 收集 CTE 别名集合（WITH a AS (...), b AS (...)），小写返回。
     * SELECT 列表中 "expr AS alias" 的别名后跟逗号/换行而非左括号，不会被此模式误匹配。
     * 包级可见，便于单元测试。
     */
    static java.util.Set<String> extractCteNames(String sql) {
        String stripped = STRING_LITERAL.matcher(sql).replaceAll("''");
        java.util.Set<String> names = new java.util.HashSet<>();
        Matcher m = CTE_ALIAS.matcher(stripped);
        while (m.find()) {
            names.add(m.group(1).toLowerCase());
        }
        return names;
    }
}
