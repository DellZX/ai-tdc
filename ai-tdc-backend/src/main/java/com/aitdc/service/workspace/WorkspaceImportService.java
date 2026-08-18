package com.aitdc.service.workspace;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.aitdc.client.TdcApiClient;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

@Service
public class WorkspaceImportService {

    private final JdbcTemplate jdbcTemplate;
    private final TdcApiClient tdcApiClient;
    private final WorkspaceSchemaService workspaceSchemaService;
    private final ObjectMapper objectMapper;

    public WorkspaceImportService(@Qualifier("aiTdcJdbcTemplate") JdbcTemplate jdbcTemplate,
                                  TdcApiClient tdcApiClient,
                                  WorkspaceSchemaService workspaceSchemaService) {
        this.jdbcTemplate = jdbcTemplate;
        this.tdcApiClient = tdcApiClient;
        this.workspaceSchemaService = workspaceSchemaService;
        this.objectMapper = new ObjectMapper();
    }

    public Map<String, Object> importTdcData(Integer userId, String tdcUrl, String tableName) throws Exception {
        validateTdcUrl(tdcUrl);
        String schema = workspaceSchemaService.initWorkspace(userId);
        List<Map<String, Object>> data = loadTdcData(tdcUrl);
        List<String> columns = new ArrayList<>(data.get(0).keySet());
        String fullTableName = schema + "." + quoteIdent(tableName);

        jdbcTemplate.execute(buildCreateTableSql(fullTableName, columns));
        jdbcTemplate.batchUpdate(buildInsertSql(fullTableName, columns), buildBatchArgs(data, columns));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("rowCount", data.size());
        result.put("columns", columns);
        return result;
    }

    private void validateTdcUrl(String tdcUrl) {
        if (tdcUrl == null || !tdcUrl.startsWith("/backend/")) {
            throw new IllegalArgumentException("TDC接口路径必须以/backend/开头");
        }
    }

    private List<Map<String, Object>> loadTdcData(String tdcUrl) throws Exception {
        String json = tdcApiClient.get(tdcUrl);
        List<Map<String, Object>> data = objectMapper.readValue(json, new TypeReference<>() {
        });
        if (data == null || data.isEmpty()) {
            throw new IllegalArgumentException("TDC接口返回数据为空");
        }
        return data;
    }

    private String buildCreateTableSql(String fullTableName, List<String> columns) {
        StringBuilder createSql = new StringBuilder("CREATE TABLE IF NOT EXISTS ");
        createSql.append(fullTableName).append(" (id BIGSERIAL PRIMARY KEY");
        for (String column : columns) {
            createSql.append(", ").append(quoteIdent(column)).append(" TEXT");
        }
        createSql.append(")");
        return createSql.toString();
    }

    private String buildInsertSql(String fullTableName, List<String> columns) {
        StringBuilder insertSql = new StringBuilder("INSERT INTO ");
        insertSql.append(fullTableName).append(" (");
        for (int index = 0; index < columns.size(); index++) {
            if (index > 0) {
                insertSql.append(", ");
            }
            insertSql.append(quoteIdent(columns.get(index)));
        }
        insertSql.append(") VALUES (");
        for (int index = 0; index < columns.size(); index++) {
            if (index > 0) {
                insertSql.append(", ");
            }
            insertSql.append("?");
        }
        insertSql.append(")");
        return insertSql.toString();
    }

    private List<Object[]> buildBatchArgs(List<Map<String, Object>> data, List<String> columns) {
        List<Object[]> batchArgs = new ArrayList<>();
        for (Map<String, Object> row : data) {
            Object[] args = new Object[columns.size()];
            for (int index = 0; index < columns.size(); index++) {
                Object value = row.get(columns.get(index));
                args[index] = value == null ? null : value.toString();
            }
            batchArgs.add(args);
        }
        return batchArgs;
    }

    private String quoteIdent(String ident) {
        return "\"" + ident.replace("\"", "\"\"") + "\"";
    }
}
