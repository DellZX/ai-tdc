package com.aitdc.service.permission;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Service;

import com.aitdc.controller.capability.CapabilityApiInfo;
import com.aitdc.controller.capability.CapabilityToolDescription;
import com.aitdc.model.BackendApi;
import com.aitdc.model.BackendApiOperation;
import com.aitdc.model.HttpMethod;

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
        Map<Integer, String> operationNameCache = new LinkedHashMap<>();
        List<CapabilityApiInfo> result = new ArrayList<>();
        for (BackendApi api : backendApiService.queryAll()) {
            HttpMethod httpMethod = resolveHttpMethod(api);
            if (httpMethod == null) {
                continue;
            }
            List<String> matchedOperations = findMatchedOperations(api.getId(), authoritySet, operationNameCache);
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

    private List<String> findMatchedOperations(Integer apiId,
                                               Set<String> authoritySet,
                                               Map<Integer, String> operationNameCache) {
        List<String> matched = new ArrayList<>();
        for (BackendApiOperation apiOperation : backendApiOperationService.queryByApiId(apiId)) {
            String operationName = resolveOperationName(apiOperation.getOperationId(), operationNameCache);
            if (operationName != null && authoritySet.contains(operationName)) {
                matched.add(operationName);
            }
        }
        return matched;
    }

    private String resolveOperationName(Integer operationId, Map<Integer, String> operationNameCache) {
        if (operationId == null) {
            return null;
        }
        if (operationNameCache.containsKey(operationId)) {
            return operationNameCache.get(operationId);
        }
        var operation = backendOperationService.queryById(operationId);
        String operationName = operation == null ? null : operation.getName();
        operationNameCache.put(operationId, operationName);
        return operationName;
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
