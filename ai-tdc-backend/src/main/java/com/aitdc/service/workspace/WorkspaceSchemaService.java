package com.aitdc.service.workspace;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.aitdc.dto.TableColumnDef;
import com.aitdc.dto.TableCreateRequest;

@Service
public class WorkspaceSchemaService {

    /** 自建表允许的列类型白名单（不含数值精度细节，varchar/decimal 由 length 补充） */
    private static final Set<String> TYPE_WHITELIST = Set.of(
        "int", "bigint", "varchar", "text", "date", "timestamp", "decimal", "numeric", "boolean"
    );
    private static final int MAX_COLUMNS = 50;

    private final JdbcTemplate jdbcTemplate;

    public WorkspaceSchemaService(@Qualifier("aiTdcJdbcTemplate") JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public String getSchemaName(Integer userId) {
        return "ws_" + userId;
    }

    public String initWorkspace(Integer userId) {
        String schema = getSchemaName(userId);
        // 以当前连接用户(admin)创建即可拥有全部权限,schema 归 userId 所有,天然隔离
        jdbcTemplate.execute("CREATE SCHEMA IF NOT EXISTS " + schema);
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

    /**
     * 在用户独立 schema(w${userId})下创建表,永不触碰原系统表。
     *
     * <p>安全约束（分层强制，二次校验）：表名必须 user_ 开头且由小写字母/数字/下划线组成；
     * 列类型必须在白名单内；列数不超过上限；主键至多一个（未显式指定时自动补 id BIGSERIAL 兜底）。</p>
     *
     * @param userId  当前用户 id
     * @param request 建表请求（含表名与列定义）
     */
    public void createTable(Integer userId, TableCreateRequest request) {
        String schema = getSchemaName(userId);
        initWorkspace(userId);

        String tableName = request.tableName().toLowerCase();
        if (!tableName.matches("^user_[a-z0-9_]*$")) {
            throw new IllegalArgumentException("表名必须以 user_ 开头，且只能由小写字母/数字/下划线组成");
        }
        if (tableExists(schema, tableName)) {
            throw new IllegalArgumentException("表已存在：" + tableName);
        }

        List<TableColumnDef> columns = request.columns();
        if (columns == null || columns.isEmpty()) {
            throw new IllegalArgumentException("至少需要一列");
        }
        if (columns.size() > MAX_COLUMNS) {
            throw new IllegalArgumentException("列数不能超过 " + MAX_COLUMNS);
        }
        List<TableColumnDef> pkColumns = columns.stream()
            .filter(col -> Boolean.TRUE.equals(col.primaryKey()))
            .toList();
        if (pkColumns.size() > 1) {
            throw new IllegalArgumentException("只能设置一个主键列");
        }

        StringBuilder ddl = new StringBuilder("CREATE TABLE ")
            .append(schema).append(".").append(quoteIdent(tableName)).append(" (");
        // 未显式指定主键时，兜底补自增 id 主键，保证每张自建表都有可用主键
        if (pkColumns.isEmpty()) {
            ddl.append("\n  id BIGSERIAL PRIMARY KEY,");
        }
        for (TableColumnDef column : columns) {
            if (!TYPE_WHITELIST.contains(column.type().toLowerCase())) {
                throw new IllegalArgumentException("不支持的列类型：" + column.type());
            }
            ddl.append("\n  ").append(buildColumnDdl(column)).append(",");
        }
        ddl.setLength(ddl.length() - 1);
        ddl.append("\n);");

        jdbcTemplate.execute(ddl.toString());
    }

    public boolean tableExists(String schema, String tableName) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM information_schema.tables WHERE table_schema = ? AND table_name = ?",
            Integer.class, schema, tableName
        );
        return count != null && count > 0;
    }

    /**
     * 生成单列 DDL，列类型由白名单映射，主键列强制 NOT NULL + PRIMARY KEY。
     */
    private String buildColumnDdl(TableColumnDef column) {
        StringBuilder sb = new StringBuilder(quoteIdent(column.name())).append(" ").append(toSqlType(column));
        if (Boolean.TRUE.equals(column.notNull()) || Boolean.TRUE.equals(column.primaryKey())) {
            sb.append(" NOT NULL");
        }
        if (Boolean.TRUE.equals(column.primaryKey())) {
            sb.append(" PRIMARY KEY");
        }
        return sb.toString();
    }

    /**
     * 列类型白名单 -> PostgreSQL 类型映射；varchar/decimal 由 length 补充精度。
     */
    private String toSqlType(TableColumnDef column) {
        String type = column.type().toLowerCase();
        Integer length = column.length();
        switch (type) {
            case "int": return "INTEGER";
            case "bigint": return "BIGINT";
            case "varchar": return "VARCHAR(" + safeLen(length, 255) + ")";
            case "text": return "TEXT";
            case "date": return "DATE";
            case "timestamp": return "TIMESTAMP";
            case "decimal":
            case "numeric": return "DECIMAL(" + safeLen(length, 18) + ",2)";
            case "boolean": return "BOOLEAN";
            default: throw new IllegalArgumentException("不支持的列类型：" + column.type());
        }
    }

    private int safeLen(Integer length, int defaultValue) {
        return length == null || length <= 0 ? defaultValue : length;
    }

    public void deleteTable(Integer userId, String tableName) {
        String fullTableName = getSchemaName(userId) + "." + quoteIdent(tableName);
        jdbcTemplate.execute("DROP TABLE IF EXISTS " + fullTableName);
    }

    private String quoteIdent(String ident) {
        return "\"" + ident.replace("\"", "\"\"") + "\"";
    }
}
