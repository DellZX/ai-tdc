package com.aitdc.controller.capability;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.model.BackendApi;
import com.aitdc.model.BackendApiOperation;
import com.aitdc.model.BackendOperation;
import com.aitdc.model.HttpMethod;
import com.aitdc.service.permission.BackendApiService;
import com.aitdc.service.permission.BackendApiOperationService;
import com.aitdc.service.permission.BackendOperationService;

/**
 * 能力展示控制器。
 *
 * <p>根据当前登录人的权限，返回其可访问的后端接口列表。
 * 前端将这些接口作为「TDC 能力」展示给用户，帮助用户了解可以
 * 通过 AI 助手调用哪些功能。</p>
 *
 * @author ai-tdc
 * @date 2026-07-14
 */
@RestController
@RequestMapping("/ai-tdc/capabilities")
public class CapabilityController {

    private final BackendApiService backendApiService;
    private final BackendApiOperationService backendApiOperationService;
    private final BackendOperationService backendOperationService;

    public CapabilityController(BackendApiService backendApiService,
                                BackendApiOperationService backendApiOperationService,
                                BackendOperationService backendOperationService) {
        this.backendApiService = backendApiService;
        this.backendApiOperationService = backendApiOperationService;
        this.backendOperationService = backendOperationService;
    }

    /**
     * 获取当前用户有权限访问的所有后端接口。
     *
     * <p>逻辑：</p>
     * <ol>
     *   <li>从 SecurityContext 获取当前用户的 authorities（leaf operation names）</li>
     *   <li>遍历所有 backend_api 记录</li>
     *   <li>对每条 API，查询其关联的 operations</li>
     *   <li>若用户 authorities 包含任一 operation name → 该 API 可访问</li>
     *   <li>返回可访问的 API 列表（含 HTTP 方法、路径、描述、匹配的操作名）</li>
     * </ol>
     *
     * @param authentication 当前认证信息（由 Spring Security 自动注入）
     * @return 用户有权限的 API 列表
     */
    @GetMapping("/my-apis")
    public List<MyApiInfo> myApis(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return List.of();
        }

        Set<String> authoritySet = authentication.getAuthorities().stream()
            .map(GrantedAuthority::getAuthority)
            .collect(Collectors.toSet());

        List<BackendApi> allApis = backendApiService.queryAll();
        List<MyApiInfo> result = new ArrayList<>();

        for (BackendApi api : allApis) {
            if (api.getPattern() == null || api.getPattern().isBlank()) {
                continue;
            }

            HttpMethod httpMethod = HttpMethod.fromId(api.getHttpMethodId());
            if (httpMethod == null) {
                continue;
            }

            List<BackendApiOperation> apiOps = backendApiOperationService.queryByApiId(api.getId());
            List<String> matchedOps = new ArrayList<>();
            for (BackendApiOperation apiOp : apiOps) {
                BackendOperation operation = backendOperationService.queryById(apiOp.getOperationId());
                if (operation == null || operation.getName() == null) {
                    continue;
                }
                if (authoritySet.contains(operation.getName())) {
                    matchedOps.add(operation.getName());
                }
            }

            if (!matchedOps.isEmpty()) {
                result.add(new MyApiInfo(
                    api.getId(),
                    httpMethod.name(),
                    api.getPattern(),
                    api.getDescription() != null ? api.getDescription() : "",
                    matchedOps
                ));
            }
        }

        return result;
    }

    /**
     * 用户可访问的 API 信息。
     *
     * @param id          API ID
     * @param method      HTTP 方法（GET/POST/PUT/DELETE 等）
     * @param pattern     URL 匹配模式
     * @param description API 描述
     * @param operations  用户拥有的关联操作名列表
     */
    public record MyApiInfo(
        Integer id,
        String method,
        String pattern,
        String description,
        List<String> operations
    ) {}
}
