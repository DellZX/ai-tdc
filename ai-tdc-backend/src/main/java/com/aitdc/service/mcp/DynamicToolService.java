package com.aitdc.service.mcp;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.ai.tool.ToolCallback;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Service;

import com.aitdc.client.TdcApiClient;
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
 * @author ai-tdc
 * @date 2026-07-15
 */
@Service
public class DynamicToolService {

    private final BackendApiService backendApiService;
    private final BackendApiOperationService backendApiOperationService;
    private final BackendOperationService backendOperationService;
    private final TdcApiClient tdcApiClient;

    public DynamicToolService(BackendApiService backendApiService,
                               BackendApiOperationService backendApiOperationService,
                               BackendOperationService backendOperationService,
                               TdcApiClient tdcApiClient) {
        this.backendApiService = backendApiService;
        this.backendApiOperationService = backendApiOperationService;
        this.backendOperationService = backendOperationService;
        this.tdcApiClient = tdcApiClient;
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

        Set<String> authoritySet = authentication.getAuthorities().stream()
            .map(GrantedAuthority::getAuthority)
            .collect(Collectors.toSet());

        List<BackendApi> allApis = backendApiService.queryAll();
        List<ToolCallback> callbacks = new ArrayList<>();

        for (BackendApi api : allApis) {
            if (api.getPattern() == null || api.getPattern().isBlank()) {
                continue;
            }
            if (api.getPattern().startsWith("/ai-tdc/")) {
                continue;
            }

            HttpMethod httpMethod = HttpMethod.fromId(api.getHttpMethodId());
            if (httpMethod == null) {
                continue;
            }

            List<BackendApiOperation> apiOps = backendApiOperationService.queryByApiId(api.getId());
            boolean hasPermission = false;
            for (BackendApiOperation apiOp : apiOps) {
                BackendOperation operation = backendOperationService.queryById(apiOp.getOperationId());
                if (operation == null || operation.getName() == null) {
                    continue;
                }
                if (authoritySet.contains(operation.getName())) {
                    hasPermission = true;
                    break;
                }
            }

            if (hasPermission) {
                callbacks.add(new DynamicApiToolCallback(api, httpMethod, tdcApiClient));
            }
        }

        return callbacks;
    }
}
