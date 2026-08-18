package com.aitdc.service.workspace;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.StatementCallback;
import org.springframework.stereotype.Service;

@Service
public class WorkspaceQueryService {

    private static final Pattern DANGER_PATTERN = Pattern.compile(
        "(?i)\\b(DROP|DELETE|UPDATE|INSERT|TRUNCATE|ALTER|CREATE|GRANT|REVOKE)\\b"
    );

    private final JdbcTemplate jdbcTemplate;
    private final ChatClient chatClient;
    private final WorkspaceSchemaService workspaceSchemaService;

    public WorkspaceQueryService(@Qualifier("aiTdcJdbcTemplate") JdbcTemplate jdbcTemplate,
                                 ChatClient chatClient,
                                 WorkspaceSchemaService workspaceSchemaService) {
        this.jdbcTemplate = jdbcTemplate;
        this.chatClient = chatClient;
        this.workspaceSchemaService = workspaceSchemaService;
    }

    public Map<String, Object> query(Integer userId, String sql) {
        validateQuerySql(sql);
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

    private void validateQuerySql(String sql) {
        if (sql == null || DANGER_PATTERN.matcher(sql).find()) {
            throw new IllegalArgumentException("仅支持 SELECT 查询");
        }
        String trimmed = sql.trim().toUpperCase();
        if (!trimmed.startsWith("SELECT") && !trimmed.startsWith("WITH")) {
            throw new IllegalArgumentException("仅支持 SELECT 查询");
        }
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
