package com.aitdc.service.workspace;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class WorkspaceSchemaService {

    private final JdbcTemplate jdbcTemplate;

    public WorkspaceSchemaService(@Qualifier("aiTdcJdbcTemplate") JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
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
        return jdbcTemplate.queryForList(
            "SELECT table_name FROM information_schema.tables WHERE table_schema = ? AND table_type = 'BASE TABLE'",
            String.class,
            getSchemaName(userId)
        );
    }

    public String getSchemaInfoText(Integer userId) {
        String schema = getSchemaName(userId);
        initWorkspace(userId);
        List<Map<String, Object>> columns = jdbcTemplate.queryForList(
            "SELECT table_name, column_name, data_type FROM information_schema.columns WHERE table_schema = ? ORDER BY table_name, ordinal_position",
            schema
        );
        Map<String, List<String>> tableColumns = new LinkedHashMap<>();
        for (Map<String, Object> column : columns) {
            String tableName = String.valueOf(column.get("table_name"));
            String columnName = String.valueOf(column.get("column_name"));
            String dataType = String.valueOf(column.get("data_type"));
            tableColumns.computeIfAbsent(tableName, key -> new ArrayList<>())
                .add(columnName + " " + dataType);
        }
        StringBuilder schemaInfo = new StringBuilder();
        for (Map.Entry<String, List<String>> entry : tableColumns.entrySet()) {
            schemaInfo.append("CREATE TABLE ").append(entry.getKey()).append(" (\n");
            schemaInfo.append("  ").append(String.join(",\n  ", entry.getValue()));
            schemaInfo.append("\n);\n\n");
        }
        return schemaInfo.toString();
    }

    public void deleteTable(Integer userId, String tableName) {
        String fullTableName = getSchemaName(userId) + "." + quoteIdent(tableName);
        jdbcTemplate.execute("DROP TABLE IF EXISTS " + fullTableName);
    }

    private String quoteIdent(String ident) {
        return "\"" + ident.replace("\"", "\"\"") + "\"";
    }
}
