package com.aitdc.service.permission;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;

import com.aitdc.mapper.BackendGroupMapper;
import com.aitdc.mapper.BackendUserGroupMapper;
import com.aitdc.model.BackendGroup;
import com.aitdc.model.BackendUserGroup;

/**
 * 部门（backend_group 组织树）服务：用户可见部门链计算 + 部门树构建。
 *
 * <p>可见性规则（纯向下）：部门知识库挂在节点 D 时，仅 D 及其下属部门的成员可见；
 * 用户可见部门节点 = 所属节点 + 沿 children 向下的全部子孙链，
 * 保证领导部门能看到子部门挂载的库，下属看不到上级部门专属的库。</p>
 *
 * @author ai-tdc
 * @date 2026-10-09
 */
@Service
public class DeptGroupService {

    private final BackendGroupMapper backendGroupMapper;
    private final BackendUserGroupMapper backendUserGroupMapper;

    public DeptGroupService(BackendGroupMapper backendGroupMapper, BackendUserGroupMapper backendUserGroupMapper) {
        this.backendGroupMapper = backendGroupMapper;
        this.backendUserGroupMapper = backendUserGroupMapper;
    }

    /**
     * 用户可见部门节点集合：所属节点 + 全部子孙节点（用户挂多个节点时取并集）。
     * 纯向下口径：领导部门可见下属部门资源，下属无权看上级部门专属资源。
     * 查询失败返回空集合，不阻塞主流程（退化为看不到部门库）。
     */
    public List<Integer> getVisibleDeptIds(Integer userId) {
        if (userId == null || userId <= 0) {
            return List.of();
        }
        List<BackendUserGroup> links;
        try {
            links = backendUserGroupMapper.selectByUserId(userId);
        } catch (Exception e) {
            return List.of();
        }
        if (links == null || links.isEmpty()) {
            return List.of();
        }
        Map<Integer, List<Integer>> childrenMap = loadChildrenMap();
        Set<Integer> visible = new LinkedHashSet<>();
        for (BackendUserGroup link : links) {
            // 从所属节点向下递归收集全部子孙节点，visited 防御脏数据成环
            Integer gid = link.getGroupId();
            if (gid == null || gid <= 0 || !visible.add(gid)) {
                continue;
            }
            java.util.Deque<Integer> stack = new java.util.ArrayDeque<>(childrenMap.getOrDefault(gid, List.of()));
            Set<Integer> visited = new HashSet<>();
            visited.add(gid);
            while (!stack.isEmpty()) {
                Integer child = stack.pop();
                if (child == null || child <= 0 || !visited.add(child)) {
                    continue;
                }
                visible.add(child);
                stack.addAll(childrenMap.getOrDefault(child, List.of()));
            }
        }
        return new ArrayList<>(visible);
    }

    /** 部门树（前端 TreeSelect 数据源），元素 key：id/parentId/name/children */
    public List<Map<String, Object>> getGroupTree() {
        List<BackendGroup> all = backendGroupMapper.selectAll();
        if (all == null || all.isEmpty()) {
            return List.of();
        }
        Map<Integer, Map<String, Object>> nodeMap = new LinkedHashMap<>();
        for (BackendGroup g : all) {
            Map<String, Object> node = new LinkedHashMap<>();
            node.put("id", g.getId());
            node.put("parentId", g.getParentId());
            node.put("name", g.getName());
            node.put("children", new ArrayList<Map<String, Object>>());
            nodeMap.put(g.getId(), node);
        }
        List<Map<String, Object>> roots = new ArrayList<>();
        for (BackendGroup g : all) {
            Map<String, Object> node = nodeMap.get(g.getId());
            Integer parentId = g.getParentId();
            // parent 缺失（脏数据）时按根节点挂载，避免节点丢失
            Map<String, Object> parent = parentId == null || parentId <= 0 ? null : nodeMap.get(parentId);
            if (parent == null) {
                roots.add(node);
            } else {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> children = (List<Map<String, Object>>) parent.get("children");
                children.add(node);
            }
        }
        return roots;
    }

    /** 部门节点 name 映射（id → name），供知识库列表回填部门名 */
    public Map<Integer, String> getGroupNameMap() {
        Map<Integer, String> nameMap = new LinkedHashMap<>();
        try {
            List<BackendGroup> all = backendGroupMapper.selectAll();
            if (all != null) {
                for (BackendGroup g : all) {
                    nameMap.put(g.getId(), g.getName());
                }
            }
        } catch (Exception e) {
            // 查询失败返回空映射，前端部门名展示为空即可
        }
        return nameMap;
    }

    /** 部门全量数据构造成 parentId → 子节点 id 列表映射，供向下递归使用；查询失败返回空映射（退化为仅自身节点） */
    private Map<Integer, List<Integer>> loadChildrenMap() {
        Map<Integer, List<Integer>> childrenMap = new LinkedHashMap<>();
        try {
            List<BackendGroup> all = backendGroupMapper.selectAll();
            if (all != null) {
                for (BackendGroup g : all) {
                    Integer parentId = g.getParentId();
                    if (parentId == null || parentId <= 0) {
                        continue;
                    }
                    childrenMap.computeIfAbsent(parentId, k -> new ArrayList<>()).add(g.getId());
                }
            }
        } catch (Exception e) {
            // 查询失败返回空映射，子孙链退化为仅自身节点
        }
        return childrenMap;
    }
}
