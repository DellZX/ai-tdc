package com.aitdc.service.workspace;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 数据权限申请服务。
 *
 * <p>用户在独立 schema 自建表的同时，可申请对原系统表（ai-tdc 主库 public schema）
 * 的<b>只读</b>访问权。申请状态以 ai_td_data_permission_apply 表为准：
 * 0 待审批 / 1 已通过 / 2 已拒绝。</p>
 *
 * <p>说明：即使审批通过，也只放开"可 SELECT 该表"的读权；写路径（UPDATE/DELETE/INSERT/
 * DDL）一律被 {@link WorkspaceQueryService} 拦截，用户永远无法修改原表。</p>
 */
@Service
public class DataPermissionService {

    /** 申请状态：待审批 */
    public static final int STATUS_PENDING = 0;
    /** 申请状态：已通过（可只读查询） */
    public static final int STATUS_APPROVED = 1;
    /** 申请状态：已拒绝 */
    public static final int STATUS_REJECTED = 2;

    private final JdbcTemplate jdbcTemplate;

    /** 内置管理员 id，用于审批操作；可通过配置 ai-tdc.permission.admin-user-id 覆盖 */
    @Value("${ai-tdc.permission.admin-user-id:1}")
    private int adminUserId;

    public DataPermissionService(@Qualifier("aiTdcJdbcTemplate") JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public int getAdminUserId() {
        return adminUserId;
    }

    /**
     * 用户发起对某原表的只读权限申请。
     *
     * @param userId    当前用户 id
     * @param tableName 目标原表名
     * @param purpose   申请用途
     * @return 状态码：0 新申请、1 已通过、2 已拒绝（重新提交置为待审批）
     */
    public int apply(Integer userId, String tableName, String purpose) {
        List<Map<String, Object>> exists = jdbcTemplate.queryForList(
            "SELECT id, status FROM ai_td_data_permission_apply WHERE user_id = ? AND table_name = ?",
            userId, tableName
        );
        if (!exists.isEmpty()) {
            Integer id = ((Number) exists.get(0).get("id")).intValue();
            Integer status = ((Number) exists.get(0).get("status")).intValue();
            if (status == STATUS_APPROVED) {
                return STATUS_APPROVED;
            }
            // 待审批或已拒绝：重置为待审批（重新提交）
            jdbcTemplate.update(
                "UPDATE ai_td_data_permission_apply SET status = ?, purpose = ?, updated_at = now() WHERE id = ?",
                STATUS_PENDING, purpose, id
            );
            return STATUS_PENDING;
        }
        jdbcTemplate.update(
            "INSERT INTO ai_td_data_permission_apply (user_id, table_name, purpose, status) VALUES (?, ?, ?, ?)",
            userId, tableName, purpose, STATUS_PENDING
        );
        return STATUS_PENDING;
    }

    /**
     * 列出当前用户的权限申请记录。
     */
    public List<Map<String, Object>> listByUser(Integer userId) {
        return jdbcTemplate.queryForList(
            "SELECT id, table_name, purpose, status, created_at, replied_at "
                + "FROM ai_td_data_permission_apply WHERE user_id = ? ORDER BY id DESC",
            userId
        );
    }

    /**
     * 撤销本人的待审批申请。
     *
     * @return 是否撤销成功
     */
    public boolean cancel(Integer userId, Integer applyId) {
        int rows = jdbcTemplate.update(
            "DELETE FROM ai_td_data_permission_apply WHERE id = ? AND user_id = ? AND status = ?",
            applyId, userId, STATUS_PENDING
        );
        return rows > 0;
    }

    /**
     * 批准某申请（仅管理员可调，Controller 层做身份校验）。
     */
    public void approve(Integer applyId) {
        jdbcTemplate.update(
            "UPDATE ai_td_data_permission_apply SET status = ?, replied_at = now(), updated_at = now() WHERE id = ?",
            STATUS_APPROVED, applyId
        );
    }

    /**
     * 拒绝某申请（仅管理员可调，Controller 层做身份校验）。
     */
    public void reject(Integer applyId) {
        jdbcTemplate.update(
            "UPDATE ai_td_data_permission_apply SET status = ?, replied_at = now(), updated_at = now() WHERE id = ?",
            STATUS_REJECTED, applyId
        );
    }

    /**
     * 查询用户当前已通过只读审批的原表名集合（供查询白名单校验使用）。
     */
    public Set<String> listPermittedTables(Integer userId) {
        return jdbcTemplate.queryForList(
            "SELECT table_name FROM ai_td_data_permission_apply WHERE user_id = ? AND status = ?",
            String.class, userId, STATUS_APPROVED
        ).stream().collect(Collectors.toSet());
    }

    /**
     * 将原始表行转成前端友好结构（snake 字段名）。
     */
    public Map<String, Object> toPermissionView(Map<String, Object> row) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", row.get("id"));
        view.put("tableName", row.get("table_name"));
        view.put("purpose", row.get("purpose"));
        view.put("status", row.get("status"));
        view.put("createdAt", row.get("created_at"));
        view.put("repliedAt", row.get("replied_at"));
        return view;
    }
}