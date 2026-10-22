package com.aitdc.service.permission;

import java.util.List;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import com.aitdc.mapper.BackendUserRoleMapper;
import com.aitdc.model.BackendUser;
import com.aitdc.model.BackendUserRole;

@Service
public class CurrentUserService {

    /**
     * 深度思考权限码（backend_operation.name，parent_id=226 与其他 ai-tdc:xxx 同层级）。
     * 前端 access.ts 使用同一字符串做显隐控制，两端必须保持一致。
     */
    public static final String DEEP_THINKING_PERMISSION = "ai-tdc:deep-thinking";

    /** 企业知识库管理权限码：创建/管理全公司可见的知识库 */
    public static final String KB_ENTERPRISE_PERMISSION = "ai-tdc:kb-enterprise";

    /** 部门知识库管理权限码：创建/管理部门可见的知识库 */
    public static final String KB_DEPARTMENT_PERMISSION = "ai-tdc:kb-department";

    /** 悬浮球功能点管理权限码：动态增删改悬浮球环形功能点（admin 默认拥有） */
    public static final String FAB_MANAGE_PERMISSION = "ai-tdc:fab-manage";

    /** center-data admin 角色固定 role_id=1（backend_role 初始化数据，全环境一致） */
    private static final int ADMIN_ROLE_ID = 1;

    private final BackendUserRoleMapper backendUserRoleMapper;

    public CurrentUserService(BackendUserRoleMapper backendUserRoleMapper) {
        this.backendUserRoleMapper = backendUserRoleMapper;
    }

    public BackendUser getCurrentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return null;
        }
        Object principal = authentication.getPrincipal();
        if (principal instanceof BackendUser user) {
            return user;
        }
        return null;
    }

    public Integer getCurrentUserId() {
        BackendUser user = getCurrentUser();
        return user == null ? null : user.getId();
    }

    public String getCurrentUsernameOrDefault(Integer userId) {
        BackendUser user = getCurrentUser();
        if (user != null && user.getUsername() != null && !user.getUsername().isBlank()) {
            return user.getUsername();
        }
        return "员工" + userId;
    }

    /**
     * 当前用户是否拥有指定权限码（backend_operation.name，经 user/group/role
     * 授权路径聚合进 authorities）。未登录视为无权限。
     */
    public boolean hasPermission(String permissionCode) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return false;
        }
        return authentication.getAuthorities().stream()
            .anyMatch(item -> permissionCode.equals(item.getAuthority()));
    }

    /**
     * 当前用户是否拥有深度思考权限（权限码 ai-tdc:deep-thinking）。
     * 深度思考模式可访问全部 ClickHouse 库，属特殊权限；未登录或无该权限码均视为无权限。
     */
    public boolean hasDeepThinkingPermission() {
        return hasPermission(DEEP_THINKING_PERMISSION);
    }

    /**
     * 当前用户是否绑定 admin 角色（backend_user_role.role_id=1，查 center-data 权限库）。
     * 未登录或查询异常均视为非 admin，不阻塞正常请求。
     */
    public boolean isAdmin() {
        Integer userId = getCurrentUserId();
        if (userId == null) {
            return false;
        }
        List<BackendUserRole> roles = backendUserRoleMapper.selectByUserId(userId);
        return roles != null && roles.stream()
            .anyMatch(role -> role.getRoleId() != null && role.getRoleId() == ADMIN_ROLE_ID);
    }
}
