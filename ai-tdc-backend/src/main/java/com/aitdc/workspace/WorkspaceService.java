package com.aitdc.workspace;

import com.aitdc.client.TdcApiClient;
import com.aitdc.rag.RagService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.StatementCallback;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.util.*;
import java.util.regex.Pattern;

@Service
public class WorkspaceService {

    private final JdbcTemplate jdbcTemplate;
    private final TdcApiClient tdcApiClient;
    private final ChatClient chatClient;
    private final RagService ragService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private static final Pattern DANGER_PATTERN = Pattern.compile(
        "(?i)\\b(DROP|DELETE|UPDATE|INSERT|TRUNCATE|ALTER|CREATE|GRANT|REVOKE)\\b"
    );

    public WorkspaceService(
        @Qualifier("aiTdcJdbcTemplate") JdbcTemplate jdbcTemplate,
        TdcApiClient tdcApiClient,
        ChatClient chatClient,
        RagService ragService
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.tdcApiClient = tdcApiClient;
        this.chatClient = chatClient;
        this.ragService = ragService;
    }

    public String getSchemaName(Integer userId) {
        return "ws_" + userId;
    }

    public String initWorkspace(Integer userId) {
        String schema = getSchemaName(userId);
        jdbcTemplate.execute("CREATE SCHEMA IF NOT EXISTS " + schema);
        jdbcTemplate.execute("GRANT ALL ON SCHEMA " + schema + " TO aitdc");
        return schema;
    }

    public List<String> listTables(Integer userId) {
        String schema = getSchemaName(userId);
        return jdbcTemplate.queryForList(
            "SELECT table_name FROM information_schema.tables WHERE table_schema = ? AND table_type = 'BASE TABLE'",
            String.class, schema
        );
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> importTdcData(Integer userId, String tdcUrl, String tableName) throws Exception {
        if (!tdcUrl.startsWith("/backend/")) {
            throw new IllegalArgumentException("TDC接口路径必须以/backend/开头");
        }
        String schema = getSchemaName(userId);
        initWorkspace(userId);

        String json = tdcApiClient.get(tdcUrl);
        List<Map<String, Object>> data = objectMapper.readValue(json, new TypeReference<>() {});
        if (data == null || data.isEmpty()) {
            throw new IllegalArgumentException("TDC接口返回数据为空");
        }

        Map<String, Object> firstRow = data.get(0);
        List<String> columns = new ArrayList<>(firstRow.keySet());
        String fullTableName = schema + "." + tableName;

        StringBuilder createSql = new StringBuilder("CREATE TABLE IF NOT EXISTS ");
        createSql.append(fullTableName).append(" (id BIGSERIAL PRIMARY KEY");
        for (String col : columns) {
            createSql.append(", ").append(quoteIdent(col)).append(" TEXT");
        }
        createSql.append(")");
        jdbcTemplate.execute(createSql.toString());

        StringBuilder insertSql = new StringBuilder("INSERT INTO ");
        insertSql.append(fullTableName).append(" (");
        for (int i = 0; i < columns.size(); i++) {
            if (i > 0) insertSql.append(", ");
            insertSql.append(quoteIdent(columns.get(i)));
        }
        insertSql.append(") VALUES (");
        for (int i = 0; i < columns.size(); i++) {
            if (i > 0) insertSql.append(", ");
            insertSql.append("?");
        }
        insertSql.append(")");

        List<Object[]> batchArgs = new ArrayList<>();
        for (Map<String, Object> row : data) {
            Object[] args = new Object[columns.size()];
            for (int i = 0; i < columns.size(); i++) {
                Object val = row.get(columns.get(i));
                args[i] = val == null ? null : val.toString();
            }
            batchArgs.add(args);
        }
        jdbcTemplate.batchUpdate(insertSql.toString(), batchArgs);

        Map<String, Object> result = new HashMap<>();
        result.put("rowCount", data.size());
        result.put("columns", columns);
        return result;
    }

    public Map<String, Object> query(Integer userId, String sql) {
        if (DANGER_PATTERN.matcher(sql).find()) {
            throw new IllegalArgumentException("仅支持 SELECT 查询");
        }
        String trimmed = sql.trim().toUpperCase();
        if (!trimmed.startsWith("SELECT") && !trimmed.startsWith("WITH")) {
            throw new IllegalArgumentException("仅支持 SELECT 查询");
        }
        String schema = getSchemaName(userId);
        String setPath = "SET search_path TO " + schema + ",public";
        return jdbcTemplate.execute((StatementCallback<Map<String, Object>>) stmt -> {
            stmt.execute(setPath);
            try (var rs = stmt.executeQuery(sql)) {
                var meta = rs.getMetaData();
                int colCount = meta.getColumnCount();
                List<String> columns = new ArrayList<>();
                for (int i = 1; i <= colCount; i++) {
                    columns.add(meta.getColumnLabel(i));
                }
                List<Map<String, Object>> rows = new ArrayList<>();
                int rowCount = 0;
                while (rs.next() && rowCount < 500) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 1; i <= colCount; i++) {
                        Object val = rs.getObject(i);
                        if (val instanceof Timestamp ts) {
                            val = ts.toString();
                        }
                        row.put(columns.get(i - 1), val);
                    }
                    rows.add(row);
                    rowCount++;
                }
                Map<String, Object> result = new HashMap<>();
                result.put("columns", columns);
                result.put("rows", rows);
                result.put("rowCount", rows.size());
                return result;
            }
        });
    }

    public Map<String, Object> aiQuery(Integer userId, String question) {
        String schemaInfo = getSchemaInfoText(userId);
        String prompt = "你是SQL专家，基于以下PostgreSQL表结构生成一个查询回答用户问题，只输出SQL语句不要解释，不要用markdown包裹，列名和表名要严格匹配。\n表结构:\n" + schemaInfo + "\n用户问题:" + question;
        String sql = chatClient.prompt().user(prompt).call().content();
        if (sql == null) sql = "";
        sql = sql.replaceAll("```sql\\s*", "").replaceAll("```\\s*", "").trim();
        try {
            Map<String, Object> queryResult = query(userId, sql);
            queryResult.put("sql", sql);
            return queryResult;
        } catch (Exception e) {
            Map<String, Object> result = new HashMap<>();
            result.put("sql", sql);
            result.put("error", e.getMessage());
            result.put("columns", Collections.emptyList());
            result.put("rows", Collections.emptyList());
            result.put("rowCount", 0);
            return result;
        }
    }

    public String getSchemaInfoText(Integer userId) {
        String schema = getSchemaName(userId);
        initWorkspace(userId);
        List<Map<String, Object>> columns = jdbcTemplate.queryForList(
            "SELECT table_name, column_name, data_type FROM information_schema.columns WHERE table_schema = ? ORDER BY table_name, ordinal_position",
            schema
        );
        Map<String, List<String>> tableCols = new LinkedHashMap<>();
        for (Map<String, Object> col : columns) {
            String table = (String) col.get("table_name");
            String colName = (String) col.get("column_name");
            String dataType = (String) col.get("data_type");
            tableCols.computeIfAbsent(table, k -> new ArrayList<>())
                .add(colName + " " + dataType);
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, List<String>> entry : tableCols.entrySet()) {
            sb.append("CREATE TABLE ").append(entry.getKey()).append(" (\n");
            sb.append("  ").append(String.join(",\n  ", entry.getValue()));
            sb.append("\n);\n\n");
        }
        return sb.toString();
    }

    public void deleteTable(Integer userId, String tableName) {
        String schema = getSchemaName(userId);
        jdbcTemplate.execute("DROP TABLE IF EXISTS " + schema + "." + quoteIdent(tableName));
    }

    private String quoteIdent(String ident) {
        return "\"" + ident.replace("\"", "\"\"") + "\"";
    }
}
