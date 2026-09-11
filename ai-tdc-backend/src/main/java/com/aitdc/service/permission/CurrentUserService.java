package com.aitdc.service.permission;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import com.aitdc.model.BackendUser;

@Service
public class CurrentUserService {

    /**
     * 深度思考权限码（backend_operation.name，parent_id=226 与其他 ai-tdc:xxx 同层级）。
     * 前端 access.ts 使用同一字符串做显隐控制，两端必须保持一致。
     */
    public static final String DEEP_THINKING_PERMISSION = "ai-tdc:deep-thinking";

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
     * 当前用户是否拥有深度思考权限（权限码 ai-tdc:deep-thinking，存于 backend_operation，
     * 经 user/group/role 授权路径聚合进 authorities）。
     * 深度思考模式可访问全部 ClickHouse 库，属特殊权限；未登录或无该权限码均视为无权限。
     */
    public boolean hasDeepThinkingPermission() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return false;
        }
        return authentication.getAuthorities().stream()
            .anyMatch(item -> DEEP_THINKING_PERMISSION.equals(item.getAuthority()));
    }
}
