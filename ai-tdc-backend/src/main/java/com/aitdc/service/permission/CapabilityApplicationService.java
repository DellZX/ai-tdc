package com.aitdc.service.permission;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Service;

import com.aitdc.vo.CapabilityApiInfo;
import com.aitdc.vo.CapabilityToolDescription;
import com.aitdc.model.BackendApi;
import com.aitdc.model.BackendApiOperation;
import com.aitdc.model.BackendOperation;
import com.aitdc.model.HttpMethod;

/**
 * Capability 层应用服务。
 *
 * <p>重构说明:listMyApis 中按 api 循环查 apiOp、按 apiOp 循环查 operation 的 N+1
 * 全部改为循环外批量预查 + 内存 Map join。</p>
 */
@Service
public class CapabilityApplicationService {

    private final BackendApiService backendApiService;
    private final BackendApiOperationService backendApiOperationService;
    private final BackendOperationService backendOperationService;

    public CapabilityApplicationService(BackendApiService backendApiService,
                                        BackendApiOperationService backendApiOperationService,
                                        BackendOperationService backendOperationService) {
        this.backendApiService = backendApiService;
        this.backendApiOperationService = backendApiOperationService;
        this.backendOperationService = backendOperationService;
    }

    public List<CapabilityApiInfo> listMyApis(Authentication authentication) {
        if (!isAuthenticated(authentication)) {
            return List.of();
        }
        Set<String> authoritySet = extractAuthorities(authentication);

        List<BackendApi> allApis = backendApiService.queryAll();
        // 一次性预查 apiOp 与 operation,避免循环单查形成 N+1
        Map<Integer, List<BackendApiOperation>> apiOpsByApiId = loadApiOpsIndex(allApis);
        Map<Integer, BackendOperation> operationById = loadOperationIndex(apiOpsByApiId);

        List<CapabilityApiInfo> result = new ArrayList<>();
        for (BackendApi api : allApis) {
            HttpMethod httpMethod = resolveHttpMethod(api);
            if (httpMethod == null) {
                continue;
            }
            List<String> matchedOperations = findMatchedOperations(api.getId(), authoritySet, apiOpsByApiId, operationById);
            if (matchedOperations.isEmpty()) {
                continue;
            }
            result.add(new CapabilityApiInfo(
                api.getId(),
                httpMethod.name(),
                api.getPattern(),
                defaultDescription(api.getDescription()),
                matchedOperations
            ));
        }
        return result;
    }

    public List<CapabilityToolDescription> listMyTools(Authentication authentication) {
        return listMyApis(authentication).stream()
            .map(api -> new CapabilityToolDescription(
                buildToolName(api.getPattern(), api.getMethod()),
                api.getDescription(),
                buildUsageExample(api.getDescription()),
                api.getMethod(),
                api.getPattern(),
                buildCategory(api.getPattern())
            ))
            .toList();
    }

    /**
     * 全量工具清单（不做权限过滤、不依赖登录身份）。
     * 供定时任务生成建议词使用：定时线程无 SecurityContext，不能走 listMyTools。
     */
    public List<CapabilityToolDescription> listAllTools() {
        List<CapabilityToolDescription> result = new ArrayList<>();
        for (BackendApi api : backendApiService.queryAll()) {
            HttpMethod httpMethod = resolveHttpMethod(api);
            if (httpMethod == null) {
                continue;
            }
            result.add(new CapabilityToolDescription(
                buildToolName(api.getPattern(), httpMethod.name()),
                api.getDescription(),
                buildUsageExample(api.getDescription()),
                httpMethod.name(),
                api.getPattern(),
                buildCategory(api.getPattern())
            ));
        }
        return result;
    }

    private boolean isAuthenticated(Authentication authentication) {
        return authentication != null && authentication.isAuthenticated();
    }

    private Set<String> extractAuthorities(Authentication authentication) {
        return authentication.getAuthorities().stream()
            .map(GrantedAuthority::getAuthority)
            .collect(Collectors.toSet());
    }

    private HttpMethod resolveHttpMethod(BackendApi api) {
        if (api == null || api.getPattern() == null || api.getPattern().isBlank()) {
            return null;
        }
        return HttpMethod.fromId(api.getHttpMethodId());
    }

    /**
     * 在内存中查找用户拥有权限且该 api 关联的 operation 名称列表。
     *
     * <p>重构后数据源从 Mapper 切换为预查的内存 Map,避免循环单查。</p>
     *
     * @param apiId api id
     * @param authoritySet 用户 authorities
     * @param apiOpsByApiId 按 apiId 索引的 apiOp 列表(替代循环 queryByApiId)
     * @param operationById 按 operationId 索引的 operation 对象(替代循环 queryById)
     * @return 命中的 operation 名称列表
     */
    private List<String> findMatchedOperations(Integer apiId,
                                                Set<String> authoritySet,
                                                Map<Integer, List<BackendApiOperation>> apiOpsByApiId,
                                                Map<Integer, BackendOperation> operationById) {
        List<BackendApiOperation> apiOps = apiOpsByApiId.get(apiId);
        if (apiOps == null || apiOps.isEmpty()) {
            return List.of();
        }
        List<String> matched = new ArrayList<>();
        for (BackendApiOperation apiOp : apiOps) {
            BackendOperation operation = operationById.get(apiOp.getOperationId());
            if (operation == null || operation.getName() == null) {
                continue;
            }
            if (authoritySet.contains(operation.getName())) {
                matched.add(operation.getName());
            }
        }
        return matched;
    }

    /**
     * 一次性批量查所有 api 关联的 apiOp,按 apiId 分组为 Map。
     * 替代 listMyApis 中循环 queryByApiId。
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
     * 替代 findMatchedOperations 中循环 queryById。
     */
    private Map<Integer, BackendOperation> loadOperationIndex(Map<Integer, List<BackendApiOperation>> apiOpsByApiId) {
        Set<Integer> operationIds = new LinkedHashSet<>();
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

    private String defaultDescription(String description) {
        return description == null ? "" : description;
    }

    private String buildToolName(String pattern, String method) {
        String cleaned = pattern.replaceAll("^/+", "").replaceAll("/+", "_");
        cleaned = cleaned.replaceAll("[^a-zA-Z0-9_]", "_");
        return "tdc_" + method.toLowerCase() + "_" + cleaned;
    }

    private String buildUsageExample(String description) {
        if (description == null || description.isBlank()) {
            return "帮我查询相关数据";
        }
        return "帮我" + description;
    }

    private String buildCategory(String pattern) {
        if (pattern.startsWith("/ai-tdc/")) {
            return "AI-TDC 内部接口";
        }
        if (pattern.startsWith("/backend/") || pattern.startsWith("/center-data/")) {
            return "Center-Data 业务接口";
        }
        return "其他接口";
    }
}
