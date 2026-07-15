package com.aitdc.service.permission;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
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

        Set<BackendOperation> leafOperations = new LinkedHashSet<>();
        Set<Integer> visited = new HashSet<>();
        for (Integer operationId : operationIds) {
            collectLeafOperations(operationId, leafOperations, visited);
        }
        return leafOperations;
    }

    /**
     * Recursively collect leaf operations starting from the given operation id.
     * A leaf is an operation with no children. Cycle-safe via the visited set.
     *
     * @param operationId starting operation id
     * @param leafOperations accumulator for leaf operations
     * @param visited set of already-visited operation ids to prevent cycles
     */
    private void collectLeafOperations(Integer operationId,
                                      Set<BackendOperation> leafOperations,
                                      Set<Integer> visited) {
        if (operationId == null || !visited.add(operationId)) {
            return;
        }
        BackendOperation operation = backendOperationMapper.selectById(operationId);
        if (operation == null) {
            return;
        }
        List<BackendOperation> children = backendOperationMapper.selectByParentId(operationId);
        if (children == null || children.isEmpty()) {
            leafOperations.add(operation);
            return;
        }
        for (BackendOperation child : children) {
            collectLeafOperations(child.getId(), leafOperations, visited);
        }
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
     * mirroring center-data {@code BackendOperationService#getById}.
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
}
