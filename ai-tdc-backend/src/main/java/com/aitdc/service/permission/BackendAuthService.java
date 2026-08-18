package com.aitdc.service.permission;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.aitdc.mapper.BackendAuthMapper;
import com.aitdc.mapper.BackendGroupAuthMapper;
import com.aitdc.mapper.BackendGroupRoleMapper;
import com.aitdc.mapper.BackendRoleAuthMapper;
import com.aitdc.mapper.BackendUserAuthMapper;
import com.aitdc.mapper.BackendUserGroupMapper;
import com.aitdc.mapper.BackendUserRoleMapper;
import com.aitdc.model.BackendAuth;
import com.aitdc.model.BackendGroupAuth;
import com.aitdc.model.BackendGroupRole;
import com.aitdc.model.BackendRoleAuth;
import com.aitdc.model.BackendUserAuth;
import com.aitdc.model.BackendUserGroup;
import com.aitdc.model.BackendUserRole;

/**
 * Aggregates all {@link BackendAuth} records granted to a user through three
 * assignment paths: direct user-auth, group-auth (via user-group), and
 * role-auth (via user-role and group-role).
 *
 * <p>重构说明:整条权限链路改为批量 IN 查询 + 内存 join,
 * 避免对每个 user_auth / group_auth / group_role / role_auth / authId 都触发一次 Mapper 单查。</p>
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Service
public class BackendAuthService {

    private final BackendUserAuthMapper backendUserAuthMapper;
    private final BackendUserGroupMapper backendUserGroupMapper;
    private final BackendGroupAuthMapper backendGroupAuthMapper;
    private final BackendGroupRoleMapper backendGroupRoleMapper;
    private final BackendUserRoleMapper backendUserRoleMapper;
    private final BackendRoleAuthMapper backendRoleAuthMapper;
    private final BackendAuthMapper backendAuthMapper;

    public BackendAuthService(BackendUserAuthMapper backendUserAuthMapper,
                              BackendUserGroupMapper backendUserGroupMapper,
                              BackendGroupAuthMapper backendGroupAuthMapper,
                              BackendGroupRoleMapper backendGroupRoleMapper,
                              BackendUserRoleMapper backendUserRoleMapper,
                              BackendRoleAuthMapper backendRoleAuthMapper,
                              BackendAuthMapper backendAuthMapper) {
        this.backendUserAuthMapper = backendUserAuthMapper;
        this.backendUserGroupMapper = backendUserGroupMapper;
        this.backendGroupAuthMapper = backendGroupAuthMapper;
        this.backendGroupRoleMapper = backendGroupRoleMapper;
        this.backendUserRoleMapper = backendUserRoleMapper;
        this.backendRoleAuthMapper = backendRoleAuthMapper;
        this.backendAuthMapper = backendAuthMapper;
    }

    /**
     * Query all auths related to a user, aggregated through three paths:
     * <ol>
     *   <li>Direct: user_auth by userId → auth by authId</li>
     *   <li>Group: user_group by userId → group_auth by groupId → auth by authId;
     *       also group_role by groupId → collect roleIds</li>
     *   <li>Role: user_role by userId + roleIds from group_role → role_auth by
     *       roleId → auth by authId</li>
     * </ol>
     * Auth records are deduplicated by id before returning.
     *
     * <p>重构后:三条链路所有 IN 查询都在循环外一次性发起,
     * 最后再用一次 selectAuthsByIds 回填 auth 对象,避免逐条 selectById。</p>
     *
     * @param userId user id
     * @return deduplicated set of all auths granted to the user
     */
    public Set<BackendAuth> queryRelByUserId(Integer userId) {
        Set<Integer> authIds = new LinkedHashSet<>();

        // Path a: 直接 user_auth → 收集 authId
        List<BackendUserAuth> userAuths = backendUserAuthMapper.selectByUserId(userId);
        for (BackendUserAuth ua : userAuths) {
            if (ua.getAuthId() != null) {
                authIds.add(ua.getAuthId());
            }
        }

        // Path b: user_group → 一次性批量查 group_auth 与 group_role
        Set<Integer> roleIds = new LinkedHashSet<>();
        List<BackendUserGroup> userGroups = backendUserGroupMapper.selectByUserId(userId);
        Set<Integer> groupIds = userGroups.stream()
            .map(BackendUserGroup::getGroupId)
            .filter(java.util.Objects::nonNull)
            .collect(Collectors.toCollection(LinkedHashSet::new));

        // 批量查所有 group 的 group_auth(替代循环 selectByGroupId)
        if (!groupIds.isEmpty()) {
            List<BackendGroupAuth> groupAuths = backendGroupAuthMapper.selectByGroupIds(groupIds);
            for (BackendGroupAuth ga : groupAuths) {
                if (ga.getAuthId() != null) {
                    authIds.add(ga.getAuthId());
                }
            }
            // 批量查所有 group 的 group_role,收集 roleId(替代循环 selectByGroupId)
            List<BackendGroupRole> groupRoles = backendGroupRoleMapper.selectByGroupIds(groupIds);
            for (BackendGroupRole gr : groupRoles) {
                if (gr.getRoleId() != null) {
                    roleIds.add(gr.getRoleId());
                }
            }
        }

        // Path c: user_role 收集 roleId + 一次性查所有 role_auth
        List<BackendUserRole> userRoles = backendUserRoleMapper.selectByUserId(userId);
        for (BackendUserRole ur : userRoles) {
            if (ur.getRoleId() != null) {
                roleIds.add(ur.getRoleId());
            }
        }
        // 批量查所有 role 的 role_auth(替代循环 selectByRoleId)
        if (!roleIds.isEmpty()) {
            List<BackendRoleAuth> roleAuths = backendRoleAuthMapper.selectByRoleIds(roleIds);
            for (BackendRoleAuth ra : roleAuths) {
                if (ra.getAuthId() != null) {
                    authIds.add(ra.getAuthId());
                }
            }
        }

        // 一次性按 id 批量回填 auth 对象(替代循环 selectById)
        if (authIds.isEmpty()) {
            return new LinkedHashSet<>();
        }
        List<BackendAuth> authList = backendAuthMapper.selectByIds(authIds);
        return new LinkedHashSet<>(authList);
    }
}
