package com.aitdc.service.permission;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.aitdc.mapper.BackendAuthMapper;
import com.aitdc.mapper.BackendGroupAuthMapper;
import com.aitdc.mapper.BackendGroupMapper;
import com.aitdc.mapper.BackendGroupRoleMapper;
import com.aitdc.mapper.BackendRoleAuthMapper;
import com.aitdc.mapper.BackendRoleMapper;
import com.aitdc.mapper.BackendUserAuthMapper;
import com.aitdc.mapper.BackendUserGroupMapper;
import com.aitdc.mapper.BackendUserRoleMapper;
import com.aitdc.model.BackendAuth;
import com.aitdc.model.BackendGroup;
import com.aitdc.model.BackendGroupAuth;
import com.aitdc.model.BackendGroupRole;
import com.aitdc.model.BackendRole;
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
    private final BackendGroupMapper backendGroupMapper;
    private final BackendRoleMapper backendRoleMapper;

    public BackendAuthService(BackendUserAuthMapper backendUserAuthMapper,
                              BackendUserGroupMapper backendUserGroupMapper,
                              BackendGroupAuthMapper backendGroupAuthMapper,
                              BackendGroupRoleMapper backendGroupRoleMapper,
                              BackendUserRoleMapper backendUserRoleMapper,
                              BackendRoleAuthMapper backendRoleAuthMapper,
                              BackendAuthMapper backendAuthMapper,
                              BackendGroupMapper backendGroupMapper,
                              BackendRoleMapper backendRoleMapper) {
        this.backendUserAuthMapper = backendUserAuthMapper;
        this.backendUserGroupMapper = backendUserGroupMapper;
        this.backendGroupAuthMapper = backendGroupAuthMapper;
        this.backendGroupRoleMapper = backendGroupRoleMapper;
        this.backendUserRoleMapper = backendUserRoleMapper;
        this.backendRoleAuthMapper = backendRoleAuthMapper;
        this.backendAuthMapper = backendAuthMapper;
        this.backendGroupMapper = backendGroupMapper;
        this.backendRoleMapper = backendRoleMapper;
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

        // Path b: user_group 直属组 → 组树向下闭包(拥有父组即继承全部子孙组,
        // 对齐 center-data BackendGroupService#queryRelById 语义) → 批量查 group_auth / group_role
        Set<Integer> roleIds = new LinkedHashSet<>();
        List<BackendUserGroup> userGroups = backendUserGroupMapper.selectByUserId(userId);
        Set<Integer> directGroupIds = userGroups.stream()
            .map(BackendUserGroup::getGroupId)
            .filter(java.util.Objects::nonNull)
            .collect(Collectors.toCollection(LinkedHashSet::new));
        Set<Integer> groupIds = expandGroupSubtree(directGroupIds);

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

        // Path c: user_role 收集 roleId(与组直挂角色合并)
        List<BackendUserRole> userRoles = backendUserRoleMapper.selectByUserId(userId);
        for (BackendUserRole ur : userRoles) {
            if (ur.getRoleId() != null) {
                roleIds.add(ur.getRoleId());
            }
        }
        // 角色树向下闭包:拥有父角色即继承全部子孙角色的 auth(对齐 center-data
        // BackendRoleService#queryRelById 语义),再批量查 role_auth
        Set<Integer> expandedRoleIds = expandRoleSubtree(roleIds);
        if (!expandedRoleIds.isEmpty()) {
            List<BackendRoleAuth> roleAuths = backendRoleAuthMapper.selectByRoleIds(expandedRoleIds);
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

    /**
     * 组树向下闭包:拥有父组即拥有其全部子孙组。
     *
     * <p>组表数据量小,一次 {@code selectAll()} 拉全量在内存建 parentId 索引后展开,
     * 避免逐层 selectByParentId 的 N+1(与 BackendOperationService 的内存树模式一致)。</p>
     *
     * @param rootGroupIds 用户直属组 id 集合
     * @return 直属组及其全部子孙组的 id 闭包
     */
    private Set<Integer> expandGroupSubtree(Set<Integer> rootGroupIds) {
        if (rootGroupIds.isEmpty()) {
            return new LinkedHashSet<>();
        }
        Map<Integer, List<Integer>> childrenByParentId = new HashMap<>();
        for (BackendGroup group : backendGroupMapper.selectAll()) {
            if (group.getId() == null || group.getParentId() == null) {
                continue;
            }
            childrenByParentId.computeIfAbsent(group.getParentId(), k -> new ArrayList<>()).add(group.getId());
        }
        return collectSubtreeIds(rootGroupIds, childrenByParentId);
    }

    /**
     * 角色树向下闭包:拥有父角色即拥有其全部子孙角色。
     *
     * @param rootRoleIds 用户/组直挂的角色 id 集合
     * @return 直挂角色及其全部子孙角色的 id 闭包
     */
    private Set<Integer> expandRoleSubtree(Set<Integer> rootRoleIds) {
        if (rootRoleIds.isEmpty()) {
            return new LinkedHashSet<>();
        }
        Map<Integer, List<Integer>> childrenByParentId = new HashMap<>();
        for (BackendRole role : backendRoleMapper.selectAll()) {
            if (role.getId() == null || role.getParentId() == null) {
                continue;
            }
            childrenByParentId.computeIfAbsent(role.getParentId(), k -> new ArrayList<>()).add(role.getId());
        }
        return collectSubtreeIds(rootRoleIds, childrenByParentId);
    }

    /**
     * 从根集合出发,沿 childrenByParentId 迭代收集全部子孙 id(含根自身)。
     *
     * <p>显式栈迭代替代递归,visited 去重防环——树数据异常成环时保证可终止。</p>
     *
     * @param rootIds 根 id 集合
     * @param childrenByParentId 按 parentId 索引的子节点列表
     * @return 子树闭包 id 集合
     */
    private Set<Integer> collectSubtreeIds(Set<Integer> rootIds, Map<Integer, List<Integer>> childrenByParentId) {
        Set<Integer> result = new LinkedHashSet<>(rootIds);
        Set<Integer> visited = new HashSet<>(rootIds);
        Deque<Integer> stack = new ArrayDeque<>(rootIds);
        while (!stack.isEmpty()) {
            List<Integer> children = childrenByParentId.get(stack.pop());
            if (children == null) {
                continue;
            }
            for (Integer child : children) {
                if (child != null && visited.add(child)) {
                    result.add(child);
                    stack.push(child);
                }
            }
        }
        return result;
    }
}
