package com.aitdc.service.permission;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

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
     * @param userId user id
     * @return deduplicated set of all auths granted to the user
     */
    public Set<BackendAuth> queryRelByUserId(Integer userId) {
        Set<Integer> authIds = new LinkedHashSet<>();

        // Path a: direct user_auth → auth
        List<BackendUserAuth> userAuths = backendUserAuthMapper.selectByUserId(userId);
        for (BackendUserAuth ua : userAuths) {
            authIds.add(ua.getAuthId());
        }

        // Path b: user_group → group_auth → auth; group_role → collect roleIds
        Set<Integer> roleIds = new LinkedHashSet<>();
        List<BackendUserGroup> userGroups = backendUserGroupMapper.selectByUserId(userId);
        for (BackendUserGroup ug : userGroups) {
            Integer groupId = ug.getGroupId();
            List<BackendGroupAuth> groupAuths = backendGroupAuthMapper.selectByGroupId(groupId);
            for (BackendGroupAuth ga : groupAuths) {
                authIds.add(ga.getAuthId());
            }
            List<BackendGroupRole> groupRoles = backendGroupRoleMapper.selectByGroupId(groupId);
            for (BackendGroupRole gr : groupRoles) {
                roleIds.add(gr.getRoleId());
            }
        }

        // Path c: user_role + group_role roleIds → role_auth → auth
        List<BackendUserRole> userRoles = backendUserRoleMapper.selectByUserId(userId);
        for (BackendUserRole ur : userRoles) {
            roleIds.add(ur.getRoleId());
        }
        for (Integer roleId : roleIds) {
            List<BackendRoleAuth> roleAuths = backendRoleAuthMapper.selectByRoleId(roleId);
            for (BackendRoleAuth ra : roleAuths) {
                authIds.add(ra.getAuthId());
            }
        }

        // Load unique auths (authIds set already deduplicates by value)
        Set<BackendAuth> result = new LinkedHashSet<>();
        for (Integer authId : authIds) {
            BackendAuth auth = backendAuthMapper.selectById(authId);
            if (auth != null) {
                result.add(auth);
            }
        }
        return result;
    }
}
