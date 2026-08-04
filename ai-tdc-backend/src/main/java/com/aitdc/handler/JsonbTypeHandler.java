package com.aitdc.handler;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;
import org.apache.ibatis.type.MappedTypes;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * PostgreSQL JSONB 字段与 Java 对象之间的 TypeHandler。
 *
 * <p>用法：在 Mapper XML 的 resultMap 中指定 typeHandler，或在 insert 中用 #{field,typeHandler=...}::jsonb。
 *
 * <p>原理：
 * <ul>
 *   <li>写入：序列化为 JSON 字符串后通过反射构造 PGobject(type=jsonb)；若驱动不存在则降级为 setString + SQL ::jsonb 强转</li>
 *   <li>读取：从 ResultSet 拿到字符串后用 Jackson 反序列化</li>
 * </ul>
 *
 * @author ai-tdc
 * @date 2026-08-03
 */
public class JsonbTypeHandler<T> extends BaseTypeHandler<T> {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final Class<T> type;

    /** PGobject 类全限定名，运行时由 postgresql 驱动提供 */
    private static final String PGOBJECT_CLASS = "org.postgresql.util.PGobject";

    public JsonbTypeHandler(Class<T> type) {
        this.type = type;
    }

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, T parameter, JdbcType jdbcType)
            throws SQLException {
        String json;
        try {
            json = MAPPER.writeValueAsString(parameter);
        } catch (Exception e) {
            throw new SQLException("Failed to serialize object to jsonb", e);
        }
        // 优先用 PGobject（类型信息更准确），驱动不存在时降级为 setString（配合 SQL ::jsonb 强转）
        Object pgObject = createPgObject(json);
        if (pgObject != null) {
            ps.setObject(i, pgObject);
        } else {
            ps.setString(i, json);
        }
    }

    /**
     * 通过反射创建 PGobject 并设置 type=jsonb、value=json。
     * 运行时若 postgresql 驱动不存在则返回 null（降级为 setString）。
     */
    private Object createPgObject(String json) {
        try {
            Class<?> clazz = Class.forName(PGOBJECT_CLASS);
            Object obj = clazz.getDeclaredConstructor().newInstance();
            clazz.getMethod("setType", String.class).invoke(obj, "jsonb");
            clazz.getMethod("setValue", String.class).invoke(obj, json);
            return obj;
        } catch (Throwable e) {
            // postgresql 驱动不在编译期 classpath，运行期若存在仍可工作；否则降级
            return null;
        }
    }

    @Override
    public T getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return parse(rs.getString(columnName));
    }

    @Override
    public T getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return parse(rs.getString(columnIndex));
    }

    @Override
    public T getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return parse(cs.getString(columnIndex));
    }

    private T parse(String json) {
        if (json == null || json.isEmpty()) {
            return null;
        }
        try {
            return MAPPER.readValue(json, type);
        } catch (Exception e) {
            // 容错：旧数据可能是纯文本，包装成对象
            try {
                return MAPPER.readValue("{\"text\":" + MAPPER.writeValueAsString(json) + "}", type);
            } catch (Exception ignored) {
                return null;
            }
        }
    }

    /**
     * 专门处理 ChatHistoryContent 的 TypeHandler。
     */
    @MappedTypes(com.aitdc.model.ChatHistoryContent.class)
    public static class ChatHistoryContentHandler extends JsonbTypeHandler<com.aitdc.model.ChatHistoryContent> {
        public ChatHistoryContentHandler() {
            super(com.aitdc.model.ChatHistoryContent.class);
        }
    }
}
