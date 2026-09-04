package com.aitdc.service.workspace;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.StatementCallback;
import org.springframework.stereotype.Service;

/**
 * 工作空间查询服务。
 *
 * <p>只读防护（分层）：① 仅允许 SELECT / WITH 开头语句，且通过危险关键字正则拦截
 * DML/DDL；② 二次校验语句中引用的所有表，必须是「用户自建表 ∪ 已通过只读审批的原表」，
 * 其余（未授权 public 表、他人 ws_ schema）一律拒绝。以此保证用户<b>永远无法修改原表</b>。</p>
 */
@Service
public class WorkspaceQueryService {

    private static final Pattern DANGER_PATTERN = Pattern.compile(
        "(?i)\\b(DROP|DELETE|UPDATE|INSERT|TRUNCATE|ALTER|CREATE|GRANT|REVOKE)\\b"
    );
    /** 从 SQL 中剥离注释与字符串字面量后留下的文本，供解析表引用 */
    private static final Pattern SQL_KEYWORD_PATTERN = Pattern.compile(
        "(?i)^(FULL|LEFT|RIGHT|INNER|CROSS|NATURAL)\\s+JOIN$"
    );
    /** FROM / JOIN 后合法表引用的后续边界关键字（遇到即终止当前表引用解析） */
    private static final Pattern BOUNDARY_PATTERN = Pattern.compile(
        "(?i)^(WHERE|GROUP|ORDER|HAVING|LIMIT|OFFSET|FETCH|FOR|UNION|INTERSECT|EXCEPT|RETURNING|AS|ON|USING)$"
    );

    private final JdbcTemplate jdbcTemplate;
    private final ChatClient chatClient;
    private final WorkspaceSchemaService workspaceSchemaService;
    private final DataPermissionService dataPermissionService;

    public WorkspaceQueryService(@Qualifier("aiTdcJdbcTemplate") JdbcTemplate jdbcTemplate,
                                 ChatClient chatClient,
                                 WorkspaceSchemaService workspaceSchemaService,
                                 DataPermissionService dataPermissionService) {
        this.jdbcTemplate = jdbcTemplate;
        this.chatClient = chatClient;
        this.workspaceSchemaService = workspaceSchemaService;
        this.dataPermissionService = dataPermissionService;
    }

    public Map<String, Object> query(Integer userId, String sql) {
        validateQuerySql(userId, sql);
        String schema = workspaceSchemaService.getSchemaName(userId);
        String setPath = "SET search_path TO " + schema + ",public";
        return jdbcTemplate.execute((StatementCallback<Map<String, Object>>) statement -> {
            statement.execute(setPath);
            try (var resultSet = statement.executeQuery(sql)) {
                var metadata = resultSet.getMetaData();
                int columnCount = metadata.getColumnCount();
                List<String> columns = readColumns(metadata, columnCount);
                List<Map<String, Object>> rows = readRows(resultSet, columns, columnCount);
                Map<String, Object> result = new HashMap<>();
                result.put("columns", columns);
                result.put("rows", rows);
                result.put("rowCount", rows.size());
                return result;
            }
        });
    }

    public Map<String, Object> aiQuery(Integer userId, String question) {
        String schemaInfo = workspaceSchemaService.getSchemaInfoText(userId);
        String sql = normalizeSql(chatClient.prompt().user(buildSqlPrompt(schemaInfo, question)).call().content());
        try {
            Map<String, Object> queryResult = query(userId, sql);
            queryResult.put("sql", sql);
            return queryResult;
        } catch (Exception error) {
            Map<String, Object> result = new HashMap<>();
            result.put("sql", sql);
            result.put("error", error.getMessage());
            result.put("columns", Collections.emptyList());
            result.put("rows", Collections.emptyList());
            result.put("rowCount", 0);
            return result;
        }
    }

    /**
     * 只读防护核心：语句类型 + 危险关键字 + 表引用白名单三重校验。
     */
    private void validateQuerySql(Integer userId, String sql) {
        String clean = stripLiteralsAndComments(sql);
        if (clean == null || clean.isBlank() || DANGER_PATTERN.matcher(clean).find()) {
            throw new IllegalArgumentException("仅支持 SELECT 查询");
        }
        String trimmed = clean.trim().toUpperCase();
        if (!trimmed.startsWith("SELECT") && !trimmed.startsWith("WITH")) {
            throw new IllegalArgumentException("仅支持 SELECT 查询");
        }

        String schema = workspaceSchemaService.getSchemaName(userId);
        Set<String> ownTables = new HashSet<>(workspaceSchemaService.listTables(userId));
        Set<String> permittedTables = dataPermissionService.listPermittedTables(userId);
        Set<String> cteNames = extractCteNames(clean);
        Set<String> allowedUnqualified = new HashSet<>(ownTables);
        allowedUnqualified.addAll(permittedTables);
        allowedUnqualified.addAll(cteNames);

        for (TableRef ref : extractTableRefs(clean)) {
            if (ref.schema() == null) {
                if (!allowedUnqualified.contains(ref.table())) {
                    throw new IllegalArgumentException("无权限访问表：" + ref.table());
                }
            } else if (ref.schema().equalsIgnoreCase(schema)) {
                if (!ownTables.contains(ref.table())) {
                    throw new IllegalArgumentException("无权限访问表：" + ref.schema() + "." + ref.table());
                }
            } else if (ref.schema().equalsIgnoreCase("public")) {
                if (!permittedTables.contains(ref.table())) {
                    throw new IllegalArgumentException("未获得原表只读权限：" + ref.table());
                }
            } else {
                throw new IllegalArgumentException("无权限访问表：" + ref.schema() + "." + ref.table());
            }
        }
    }

    /**
     * 记录一个表引用：schema 为 null 表示未限定 schema（按 search_path 解析）。
     */
    private record TableRef(String schema, String table) {
    }

    /**
     * 剥离 -- 单行注释、/* *\/ 块注释、单引号字符串与美元引用 $tag$...$tag$，
     * 替换为等价空格，避免解析被字符串内容干扰。
     */
    static String stripLiteralsAndComments(String sql) {
        if (sql == null) {
            return null;
        }
        char[] chars = sql.toCharArray();
        StringBuilder sb = new StringBuilder(chars.length);
        int i = 0;
        int n = chars.length;
        while (i < n) {
            char c = chars[i];
            // 行注释
            if (c == '-' && i + 1 < n && chars[i + 1] == '-') {
                while (i < n && chars[i] != '\n') {
                    i++;
                }
                sb.append(' ');
                continue;
            }
            // 块注释
            if (c == '/' && i + 1 < n && chars[i + 1] == '*') {
                i += 2;
                while (i + 1 < n && !(chars[i] == '*' && chars[i + 1] == '/')) {
                    i++;
                }
                i = Math.min(i + 2, n);
                sb.append(' ');
                continue;
            }
            // 美元引用 $$...$$ / $tag$...$tag$
            if (c == '$') {
                int end = findDollarQuoteEnd(chars, i, n);
                if (end >= 0) {
                    i = end;
                    sb.append(' ');
                    continue;
                }
            }
            // 单引号字符串（含 '' 转义）
            if (c == '\'') {
                i = skipSingleQuoted(chars, i, n);
                sb.append(' ');
                continue;
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    private static int findDollarQuoteEnd(char[] chars, int start, int n) {
        int tagEnd = start + 1;
        while (tagEnd < n && Character.isLetterOrDigit(chars[tagEnd])) {
            tagEnd++;
        }
        if (tagEnd >= n || chars[tagEnd] != '$') {
            return -1;
        }
        String tag = new String(chars, start, tagEnd - start + 1);
        int idx = new String(chars).indexOf(tag, tagEnd + 1);
        return idx < 0 ? -1 : idx + tag.length();
    }

    private static int skipSingleQuoted(char[] chars, int start, int n) {
        int i = start + 1;
        while (i < n) {
            if (chars[i] == '\'') {
                if (i + 1 < n && chars[i + 1] == '\'') {
                    i += 2;
                    continue;
                }
                return i + 1;
            }
            i++;
        }
        return n;
    }

    /**
     * 提取 WITH ... AS (... ) 中定义的 CTE 别名（用户临时关系，属于合法表引用）。
     */
    static Set<String> extractCteNames(String clean) {
        Set<String> ctes = new HashSet<>();
        String upper = clean.toUpperCase();
        int idx = 0;
        while ((idx = upper.indexOf("WITH", idx)) >= 0) {
            int from = idx + 4;
            // 跳过 WITH ... AS 取别名：读取到 AS 关键字前的标识符
            int nameEnd = readIdentifierEnd(clean, from);
            if (nameEnd <= from) {
                idx = from;
                continue;
            }
            String cteName = clean.substring(from, nameEnd).trim();
            if (!cteName.isEmpty() && cteName.chars().allMatch(c -> Character.isLetterOrDigit(c) || c == '_')) {
                String[] parts = cteName.split("\\s+");
                if (parts.length > 0) {
                    ctes.add(parts[0].replace("\"", ""));
                }
            }
            idx = nameEnd;
        }
        return ctes;
    }

    private static int readIdentifierEnd(String s, int from) {
        int i = from;
        int n = s.length();
        while (i < n && !Character.isWhitespace(s.charAt(i)) && s.charAt(i) != ',' && s.charAt(i) != '(') {
            i++;
        }
        return i;
    }

    /**
     * 提取 FROM / JOIN 及其逗号延续位置的表引用，返回去引号后的 (schema, table) 对。
     * <p>整串 token 线性扫描，遇到 FROM/JOIN 才解析其后的表表达式；
     * 子查询 `(...)` 不作为表引用（其内部 FROM 仍会被主循环扫描到），
     * 并消费紧跟表名的普通标识符作为别名，避免把别名误判为表。</p>
     */
    static List<TableRef> extractTableRefs(String clean) {
        List<TableRef> refs = new ArrayList<>();
        String[] tokens = clean.split("\\s+");
        int n = tokens.length;
        for (int i = 0; i < n; i++) {
            String t = normalizeToken(tokens[i]);
            if (t == null) {
                continue;
            }
            boolean isJoin = isJoinKeyword(t);
            boolean isFrom = t.equals("FROM");
            if (isFrom || isJoin) {
                parseTableTokens(tokens, i + 1, refs);
            }
        }
        return refs;
    }

    /**
     * 从 FROM/JOIN 后的位置开始，按逗号分隔解析表表达式（可带 schema 限定与别名）。
     */
    private static void parseTableTokens(String[] tokens, int from, List<TableRef> refs) {
        int n = tokens.length;
        int i = from;
        while (i < n) {
            String t = normalizeToken(tokens[i]);
            if (t == null) {
                i++;
                continue;
            }
            if (BOUNDARY_PATTERN.matcher(t).matches() || isJoinKeyword(t)) {
                return; // 表表达式已结束
            }
            if (t.equals(",")) {
                i++;
                continue; // 逗号分隔的下一张表
            }
            if (t.startsWith("(")) {
                i = skipParenthesized(tokens, i); // 内联子视图，其内部 FROM 交由主循环处理
                continue;
            }
            // 组装表名（兼容 "schema.table" 单 token 与 "schema . table" 三 token 两种写法）
            String name = tokens[i];
            i++;
            if (i < n && tokens[i].equals(".")) {
                if (i + 1 < n) {
                    name = name + "." + tokens[i + 1];
                    i += 2;
                } else {
                    return;
                }
            }
            addRef(refs, name);
            // 消费别名：紧跟的普通标识符（非边界/连接/点/左括号）即别名，跳过
            if (i < n && isPlainAlias(tokens[i])) {
                i++;
            }
        }
    }

    private static boolean isPlainAlias(String token) {
        String t = normalizeToken(token);
        if (t == null || t.startsWith("(") || t.equals(".") || t.equals(",")) {
            return false;
        }
        return !BOUNDARY_PATTERN.matcher(t).matches() && !isJoinKeyword(t);
    }

    private static void addRef(List<TableRef> refs, String qualified) {
        String cleaned = qualified.replace("\"", "");
        refs.add(parseRef(cleaned));
    }

    private static TableRef parseRef(String qualified) {
        if (qualified.isEmpty()) {
            return new TableRef(null, qualified);
        }
        int dot = qualified.indexOf('.');
        if (dot < 0) {
            return new TableRef(null, qualified);
        }
        return new TableRef(qualified.substring(0, dot), qualified.substring(dot + 1));
    }

    private static String normalizeToken(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        return token.toUpperCase();
    }

    private static boolean isJoinKeyword(String token) {
        if (token == null) {
            return false;
        }
        if (token.equals("JOIN")) {
            return true;
        }
        return SQL_KEYWORD_PATTERN.matcher(token).matches();
    }

    private static int skipParenthesized(String[] tokens, int openIdx) {
        int depth = 0;
        for (int i = openIdx; i < tokens.length; i++) {
            String tok = tokens[i];
            int open = tok.length() - tok.replace("(", "").length();
            int close = tok.length() - tok.replace(")", "").length();
            depth += open - close;
            if (depth <= 0) {
                return i;
            }
        }
        return tokens.length - 1;
    }

    private String buildSqlPrompt(String schemaInfo, String question) {
        return "你是SQL专家，基于以下PostgreSQL表结构生成一个查询回答用户问题，只输出SQL语句不要解释，不要用markdown包裹，列名和表名要严格匹配。\n表结构:\n"
            + schemaInfo + "\n用户问题:" + question;
    }

    private String normalizeSql(String sql) {
        if (sql == null) {
            return "";
        }
        return sql.replaceAll("```sql\\s*", "").replaceAll("```\\s*", "").trim();
    }

    private List<String> readColumns(java.sql.ResultSetMetaData metadata, int columnCount) throws SQLException {
        List<String> columns = new ArrayList<>();
        for (int index = 1; index <= columnCount; index++) {
            columns.add(metadata.getColumnLabel(index));
        }
        return columns;
    }

    private List<Map<String, Object>> readRows(java.sql.ResultSet resultSet,
                                               List<String> columns,
                                               int columnCount) throws SQLException {
        List<Map<String, Object>> rows = new ArrayList<>();
        int rowCount = 0;
        while (resultSet.next() && rowCount < 500) {
            Map<String, Object> row = new LinkedHashMap<>();
            for (int index = 1; index <= columnCount; index++) {
                Object value = resultSet.getObject(index);
                if (value instanceof LocalDateTime timestamp) {
                    // 转为 epoch 毫秒,避免直接 toString 输出格式不一致
                    value = timestamp.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
                }
                row.put(columns.get(index - 1), value);
            }
            rows.add(row);
            rowCount++;
        }
        return rows;
    }
}