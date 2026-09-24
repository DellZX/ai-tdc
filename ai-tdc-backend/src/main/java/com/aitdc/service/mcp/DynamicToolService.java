package com.aitdc.service.mcp;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import org.springframework.ai.tool.ToolCallback;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Service;

import com.aitdc.client.TdcApiClient;
import com.aitdc.dto.ApiEndpointMetadata;
import com.aitdc.dto.ApiParamMetadata;
import com.aitdc.mcp.tool.DynamicApiToolCallback;
import com.aitdc.model.BackendApi;
import com.aitdc.model.BackendApiOperation;
import com.aitdc.model.BackendOperation;
import com.aitdc.model.HttpMethod;
import com.aitdc.service.permission.BackendApiService;
import com.aitdc.service.permission.BackendApiOperationService;
import com.aitdc.service.permission.BackendOperationService;

/**
 * 动态工具服务。
 *
 * <p>根据当前登录用户的权限，生成对应的 {@link ToolCallback} 列表，
 * 使大模型能够通过 function calling 调用用户有权限访问的后端接口。</p>
 *
 * <p>权限过滤逻辑与 {@code CapabilityController.myApis()} 一致：
 * 遍历所有 backend_api，检查用户 authorities 是否包含该 API 关联的任一 operation。</p>
 *
 * <p>缓存策略（双层）：
 * <ul>
 *   <li>callbackCache：apiId -> ToolCallback，全局共享。DynamicApiToolCallback 无状态
 *       （schema/desc 构造时计算完毕，TdcApiClient 单例），可安全共享。</li>
 *   <li>userPermittedApiIdsCache：userId -> 该用户有权限的 apiId 列表。
 *       第一次请求时按 authorities 计算并缓存，后续请求直接命中，避免每次 N+1 查 operation。</li>
 * </ul>
 * 权限变更时调用 {@link #invalidateUserCache(Integer)}；api 元信息变更时调用 {@link #invalidateAllCache()}。</p>
 *
 * <p>重构说明:权限快照计算与 callback 构造改为批量预查 + 内存 Map join,
 * 避免对每个 api 单独查 apiOp、每个 apiOp 单独查 operation 形成 N+1。</p>
 *
 * @author ai-tdc
 * @date 2026-07-15
 */
@Service
public class DynamicToolService {

    private final BackendApiService backendApiService;
    private final BackendApiOperationService backendApiOperationService;
    private final BackendOperationService backendOperationService;
    private final TdcApiClient tdcApiClient;
    private final ApiMetadataService apiMetadataService;

    /** apiId -> ToolCallback 实例缓存（callback 无状态，可全局共享） */
    private final Map<Integer, ToolCallback> callbackCache = new ConcurrentHashMap<>();

    /** userId -> 该用户有权限的 apiId 列表（权限快照） */
    private final Map<Integer, List<Integer>> userPermittedApiIdsCache = new ConcurrentHashMap<>();

    public DynamicToolService(BackendApiService backendApiService,
                               BackendApiOperationService backendApiOperationService,
                               BackendOperationService backendOperationService,
                               TdcApiClient tdcApiClient,
                               ApiMetadataService apiMetadataService) {
        this.backendApiService = backendApiService;
        this.backendApiOperationService = backendApiOperationService;
        this.backendOperationService = backendOperationService;
        this.tdcApiClient = tdcApiClient;
        this.apiMetadataService = apiMetadataService;
    }

    /**
     * 为当前用户生成动态工具回调列表。
     *
     * @param authentication 当前认证信息
     * @return 用户有权限的 API 对应的 ToolCallback 列表
     */
    public List<ToolCallback> getToolCallbacksForUser(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return List.of();
        }

        Integer userId = extractUserId(authentication);
        if (userId == null) {
            // 无法解析 userId 时走无缓存路径，保证功能可用
            return buildToolCallbacksWithoutCache(authentication);
        }

        // 双检：缓存未命中时用当前 authentication 计算权限快照
        List<Integer> permittedApiIds = userPermittedApiIdsCache.get(userId);
        if (permittedApiIds == null) {
            permittedApiIds = resolvePermittedApiIds(authentication, userId);
        }

        // 用全量 api 列表构造 apiId -> BackendApi 索引,避免每个 apiId 都触发 queryAll() 形成 N+1
        Map<Integer, BackendApi> apiById = loadApiIndex();
        List<ToolCallback> callbacks = new ArrayList<>(permittedApiIds.size());
        for (Integer apiId : permittedApiIds) {
            ToolCallback callback = callbackCache.computeIfAbsent(apiId, id -> buildCallback(apiById.get(id)));
            if (callback != null) {
                callbacks.add(callback);
            }
        }
        return callbacks;
    }

    /**
     * 失效指定用户的权限快照缓存。在用户角色/权限变更时调用。
     */
    public void invalidateUserCache(Integer userId) {
        if (userId != null) {
            userPermittedApiIdsCache.remove(userId);
        }
    }

    /**
     * 失效所有缓存（api 元信息变更时调用，如新增 backend_api 记录）。
     */
    public void invalidateAllCache() {
        callbackCache.clear();
        userPermittedApiIdsCache.clear();
    }

    private Integer extractUserId(Authentication authentication) {
        Object principal = authentication.getPrincipal();
        // 兼容常见 principal 形式：Integer / Number / 其他（暂返回 null）
        if (principal instanceof Integer id) {
            return id;
        }
        if (principal instanceof Number num) {
            return num.intValue();
        }
        return null;
    }

    /**
     * 按当前 authentication 计算用户有权限的 apiId 列表，并写入缓存。
     * 第一次请求或缓存失效后调用。
     *
     * <p>重构后:一次性查全量 api、批量查所有 api 的 apiOp、批量查所有涉及的 operation,
     * 在内存中按 id join 完成 hasPermission 判定。</p>
     */
    private List<Integer> resolvePermittedApiIds(Authentication authentication, Integer userId) {
        Set<String> authoritySet = authentication.getAuthorities().stream()
            .map(GrantedAuthority::getAuthority)
            .collect(Collectors.toSet());

        List<BackendApi> allApis = backendApiService.queryAll();
        // 内存中完成权限判定,不再触发 N+1
        Map<Integer, List<BackendApiOperation>> apiOpsByApiId = loadApiOpsIndex(allApis);
        Map<Integer, BackendOperation> operationById = loadOperationIndex(apiOpsByApiId);

        List<Integer> permitted = new ArrayList<>();
        for (BackendApi api : allApis) {
            if (!isApiEligible(api) || api.getId() == null) {
                continue;
            }
            if (hasPermission(api.getId(), authoritySet, apiOpsByApiId, operationById)) {
                permitted.add(api.getId());
            }
        }
        userPermittedApiIdsCache.put(userId, permitted);
        return permitted;
    }

    /**
     * 无缓存兜底路径：按 authentication 实时计算并构造 callback。
     * 仅用于无法解析 userId 时。
     *
     * <p>重构后同样走批量预查 + 内存 join。</p>
     */
    private List<ToolCallback> buildToolCallbacksWithoutCache(Authentication authentication) {
        Set<String> authoritySet = authentication.getAuthorities().stream()
            .map(GrantedAuthority::getAuthority)
            .collect(Collectors.toSet());

        List<BackendApi> allApis = backendApiService.queryAll();
        Map<Integer, List<BackendApiOperation>> apiOpsByApiId = loadApiOpsIndex(allApis);
        Map<Integer, BackendOperation> operationById = loadOperationIndex(apiOpsByApiId);

        List<ToolCallback> callbacks = new ArrayList<>();
        for (BackendApi api : allApis) {
            if (!isApiEligible(api) || api.getId() == null) {
                continue;
            }
            if (!hasPermission(api.getId(), authoritySet, apiOpsByApiId, operationById)) {
                continue;
            }
            ToolCallback callback = buildCallback(api);
            if (callback != null) {
                callbacks.add(callback);
            }
        }
        return callbacks;
    }

    private boolean isApiEligible(BackendApi api) {
        if (api.getPattern() == null || api.getPattern().isBlank()) {
            return false;
        }
        // ai-tdc 自身接口不走动态工具（避免循环调用）
        return !api.getPattern().startsWith("/ai-tdc/");
    }

    /**
     * 在内存中判断用户是否拥有访问某 api 的权限。
     *
     * <p>重构后数据源从 Mapper 切换为预查的内存 Map,避免循环单查。</p>
     *
     * @param apiId api id
     * @param authoritySet 用户 authorities
     * @param apiOpsByApiId 按 apiId 索引的 apiOp 列表(替代 queryByApiId 循环单查)
     * @param operationById 按 operationId 索引的 operation 对象(替代 queryById 循环单查)
     * @return 命中任一关联 operation 即返回 true
     */
    private boolean hasPermission(Integer apiId,
                                  Set<String> authoritySet,
                                  Map<Integer, List<BackendApiOperation>> apiOpsByApiId,
                                  Map<Integer, BackendOperation> operationById) {
        List<BackendApiOperation> apiOps = apiOpsByApiId.get(apiId);
        if (apiOps == null || apiOps.isEmpty()) {
            return false;
        }
        for (BackendApiOperation apiOp : apiOps) {
            BackendOperation operation = operationById.get(apiOp.getOperationId());
            if (operation == null || operation.getName() == null) {
                continue;
            }
            if (authoritySet.contains(operation.getName())) {
                return true;
            }
        }
        return false;
    }

    private ToolCallback buildCallback(BackendApi api) {
        if (api == null) {
            return null;
        }
        HttpMethod httpMethod = HttpMethod.fromId(api.getHttpMethodId());
        if (httpMethod == null) {
            return null;
        }
        // 挂接 center-data 反射元数据：命中则生成精确 params schema，未命中降级开放 schema
        ApiEndpointMetadata metadata = apiMetadataService.findEndpoint(api.getPattern(), httpMethod);
        List<ApiParamMetadata> paramMetadata =
                metadata == null || metadata.params() == null ? List.of() : metadata.params();
        return new DynamicApiToolCallback(api, httpMethod, tdcApiClient, paramMetadata);
    }

    /**
     * 一次性查全量 api,构造 apiId -> BackendApi 索引,供 callbackCache 回填时复用。
     * 替代旧版 buildCallbackByApiId 中每个 apiId 都触发 queryAll() 的 N+1。
     */
    private Map<Integer, BackendApi> loadApiIndex() {
        List<BackendApi> allApis = backendApiService.queryAll();
        Map<Integer, BackendApi> apiById = new LinkedHashMap<>(allApis.size());
        for (BackendApi api : allApis) {
            if (api.getId() != null) {
                apiById.put(api.getId(), api);
            }
        }
        return apiById;
    }

    /**
     * 一次性批量查所有 api 关联的 apiOp,按 apiId 分组为 Map。
     * 替代 hasPermission 中循环 queryByApiId。
     */
    private Map<Integer, List<BackendApiOperation>> loadApiOpsIndex(List<BackendApi> allApis) {
        List<Integer> apiIds = new ArrayList<>(allApis.size());
        for (BackendApi api : allApis) {
            if (api.getId() != null) {
                apiIds.add(api.getId());
            }
        }
        if (apiIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<BackendApiOperation> allApiOps = backendApiOperationService.queryByApiIds(apiIds);
        Map<Integer, List<BackendApiOperation>> result = new LinkedHashMap<>(apiIds.size());
        for (BackendApiOperation apiOp : allApiOps) {
            result.computeIfAbsent(apiOp.getApiId(), k -> new ArrayList<>()).add(apiOp);
        }
        return result;
    }

    /**
     * 一次性批量查所有 operationId 对应的 operation,按 id 索引为 Map。
     * 替代 hasPermission 中循环 queryById。
     */
    private Map<Integer, BackendOperation> loadOperationIndex(Map<Integer, List<BackendApiOperation>> apiOpsByApiId) {
        Set<Integer> operationIds = new java.util.LinkedHashSet<>();
        for (List<BackendApiOperation> apiOps : apiOpsByApiId.values()) {
            for (BackendApiOperation apiOp : apiOps) {
                if (apiOp.getOperationId() != null) {
                    operationIds.add(apiOp.getOperationId());
                }
            }
        }
        if (operationIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<BackendOperation> operations = backendOperationService.queryByIds(operationIds);
        Map<Integer, BackendOperation> result = new LinkedHashMap<>(operations.size());
        for (BackendOperation op : operations) {
            if (op.getId() != null) {
                result.put(op.getId(), op);
            }
        }
        return result;
    }
}
