package com.aitdc.service.permission;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;

import com.aitdc.mapper.BackendAuthMapper;
import com.aitdc.mapper.BackendOperationMapper;
import com.aitdc.model.BackendAuth;
import com.aitdc.model.BackendOperation;

/**
 * Resolves the set of leaf operations granted to a user. Leaf operations
 * (operations with no children) are used as Spring Security granted
 * authorities.
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Service
public class BackendOperationService {

    private final BackendAuthService backendAuthService;
    private final BackendAuthMapper backendAuthMapper;
    private final BackendOperationMapper backendOperationMapper;

    public BackendOperationService(BackendAuthService backendAuthService,
                                   BackendAuthMapper backendAuthMapper,
                                   BackendOperationMapper backendOperationMapper) {
        this.backendAuthService = backendAuthService;
        this.backendAuthMapper = backendAuthMapper;
        this.backendOperationMapper = backendOperationMapper;
    }

    /**
     * Query all leaf operations granted to a user.
     * <ol>
     *   <li>Load all auths via {@link BackendAuthService#queryRelByUserId}</li>
     *   <li>Filter to type=OPERATION auths</li>
     *   <li>For each auth, load the operation by item_id</li>
     *   <li>Recursively traverse down the operation tree to find leaf nodes
     *       (operations with no children)</li>
     * </ol>
     *
     * <p>重构说明:递归改为内存遍历——一次性 {@code selectAll()} 加载整张操作表,
     * 在内存中按 parentId 构建父子树后递归,避免每层递归都触发 selectById / selectByParentId 的 N+1。</p>
     *
     * @param userId user id
     * @return set of all leaf operations the user is authorized for
     */
    public Set<BackendOperation> queryLeafByUserId(Integer userId) {
        Set<BackendAuth> auths = backendAuthService.queryRelByUserId(userId);
        Set<Integer> operationIds = new LinkedHashSet<>();
        for (BackendAuth auth : auths) {
            if (auth.getType() != null
                    && auth.getType() == BackendAuth.Type.OPERATION.getValue()) {
                operationIds.add(auth.getItemId());
            }
        }

        // 一次性加载整张 operation 表,后续递归在内存中完成,避免 N+1
        List<BackendOperation> allOperations = backendOperationMapper.selectAll();
        Map<Integer, BackendOperation> operationById = new LinkedHashMap<>(allOperations.size());
        Map<Integer, List<BackendOperation>> childrenByParentId = new LinkedHashMap<>(allOperations.size());
        for (BackendOperation op : allOperations) {
            if (op.getId() == null) {
                continue;
            }
            operationById.put(op.getId(), op);
            Integer parentId = op.getParentId();
            if (parentId != null) {
                childrenByParentId
                    .computeIfAbsent(parentId, k -> new ArrayList<>())
                    .add(op);
            }
        }

        Set<BackendOperation> leafOperations = new LinkedHashSet<>();
        Set<Integer> visited = new HashSet<>();
        for (Integer operationId : operationIds) {
            leafOperations.addAll(collectLeafOperations(operationId, operationById, childrenByParentId, visited));
        }
        return leafOperations;
    }

    /**
     * 在内存中递归收集以 operationId 为根的子树下所有叶子节点。
     *
     * <p>重构说明:不再以累加器参数传递中间状态(违反 architecture.md 规则 5),
     * 改为方法内构造结果集并由调用方合并;数据源从 Mapper 切换为内存 Map,避免递归 N+1。</p>
     *
     * @param operationId 起始 operation id
     * @param operationById 全量 operation 按 id 索引(用于根据根 id 取节点信息)
     * @param childrenByParentId 按 parentId 索引的子节点列表(替代 selectByParentId)
     * @param visited 已访问节点 id,防止环
     * @return 以该节点为根的子树下所有叶子 operation
     */
    private Set<BackendOperation> collectLeafOperations(Integer operationId,
                                                       Map<Integer, BackendOperation> operationById,
                                                       Map<Integer, List<BackendOperation>> childrenByParentId,
                                                       Set<Integer> visited) {
        Set<BackendOperation> leaves = new LinkedHashSet<>();
        if (operationId == null || !visited.add(operationId)) {
            return leaves;
        }
        // 根节点可能不在 operationById 中(已被删除),直接跳过
        BackendOperation operation = operationById.get(operationId);
        if (operation == null) {
            return leaves;
        }
        List<BackendOperation> children = childrenByParentId.get(operationId);
        if (children == null || children.isEmpty()) {
            leaves.add(operation);
            return leaves;
        }
        for (BackendOperation child : children) {
            leaves.addAll(collectLeafOperations(child.getId(), operationById, childrenByParentId, visited));
        }
        return leaves;
    }

    /**
     * Query the names of all leaf operations granted to a user. These names
     * are used as Spring Security granted authority strings.
     *
     * @param userId user id
     * @return set of leaf operation names
     */
    public Set<String> queryAuthorityNamesByUserId(Integer userId) {
        Set<BackendOperation> leafOps = queryLeafByUserId(userId);
        Set<String> names = new LinkedHashSet<>();
        for (BackendOperation op : leafOps) {
            if (op.getName() != null) {
                names.add(op.getName());
            }
        }
        return names;
    }

    /**
     * Query an operation by its primary key.
     *
     * <p>Used by URL-level permission check ({@code SecurityConfig.hasPermission})
     * to resolve operation names from {@code backend_api_operation} links,
     * mirroring center-data {@code BackendOperationService#getById}.</p>
     *
     * @param id operation id
     * @return matching operation, or null
     */
    public BackendOperation queryById(Integer id) {
        if (id == null) {
            return null;
        }
        return backendOperationMapper.selectById(id);
    }

    /**
     * 批量按 id IN 查询 operation,内部对空集合兜底。
     * 用于上层 Service 在已收集到 operationId 集合后一次性回填 operation 对象,
     * 替代循环单查 queryById 形成 N+1。
     *
     * @param ids operation id 集合
     * @return 命中的 operation 列表;入参为空时返回空列表
     */
    public List<BackendOperation> queryByIds(Collection<Integer> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        // 复用 selectAll + 内存过滤,避免再加一条 IN SQL;操作表量级小,内存过滤足够
        List<BackendOperation> all = backendOperationMapper.selectAll();
        Set<Integer> idSet = new HashSet<>(ids);
        List<BackendOperation> result = new ArrayList<>(idSet.size());
        for (BackendOperation op : all) {
            if (op.getId() != null && idSet.contains(op.getId())) {
                result.add(op);
            }
        }
        return result;
    }
}
