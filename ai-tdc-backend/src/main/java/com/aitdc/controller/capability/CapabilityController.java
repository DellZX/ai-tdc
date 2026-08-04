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
     * 获取当前用户的工具能力描述列表。
     *
     * <p>与 {@link #myApis(Authentication)} 使用相同的权限过滤逻辑，
     * 但返回值包含工具名称、使用示例等前端展示所需信息。</p>
     *
     * @param authentication 当前认证信息
     * @return 工具描述列表
     */
    @GetMapping("/my-tools")
    public List<ToolDescription> myTools(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return List.of();
        }

        Set<String> authoritySet = authentication.getAuthorities().stream()
            .map(GrantedAuthority::getAuthority)
            .collect(Collectors.toSet());

        List<BackendApi> allApis = backendApiService.queryAll();
        List<ToolDescription> result = new ArrayList<>();

        for (BackendApi api : allApis) {
            if (api.getPattern() == null || api.getPattern().isBlank()) {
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
                String toolName = generateToolName(api.getPattern(), httpMethod);
                String description = api.getDescription() != null ? api.getDescription() : "调用 TDC 接口";
                String usageExample = generateUsageExample(description);
                String category = getCategory(api.getPattern());

                result.add(new ToolDescription(
                    toolName,
                    description,
                    usageExample,
                    httpMethod.name(),
                    api.getPattern(),
                    category
                ));
            }
        }

        return result;
    }

    /**
     * 从 API pattern + HTTP 方法生成工具名（包含方法以避免 GET/POST 同路径导致重名）。
     * GET  /backend/chart/query → tdc_get_backend_chart_query
     * POST /backend/chart/query → tdc_post_backend_chart_query
     */
    private String generateToolName(String pattern, HttpMethod method) {
        String cleaned = pattern.replaceAll("^/+", "").replaceAll("/+", "_");
        cleaned = cleaned.replaceAll("[^a-zA-Z0-9_]", "_");
        return "tdc_" + method.name().toLowerCase() + "_" + cleaned;
    }

    /**
     * 从接口描述生成使用示例。
     */
    private String generateUsageExample(String description) {
        if (description == null || description.isBlank()) {
            return "帮我查询相关数据";
        }
        return "帮我" + description;
    }

    /**
     * 根据接口路径分类。
     */
    private String getCategory(String pattern) {
        if (pattern.startsWith("/ai-tdc/")) return "AI-TDC 内部接口";
        if (pattern.startsWith("/backend/") || pattern.startsWith("/center-data/")) return "Center-Data 业务接口";
        return "其他接口";
    }

    /**
     * 用户可访问的 API 信息。
     *
     * <p>使用普通静态内部类而非 record，避免 JDK 25 编译的 record 字节码在运行时
     * 触发 {@link NoSuchMethodError}（与 SecurityConfig.CustomAuthorizationResult 同一问题）。</p>
     */
    public static final class MyApiInfo {
        private final Integer id;
        private final String method;
        private final String pattern;
        private final String description;
        private final List<String> operations;

        public MyApiInfo(Integer id, String method, String pattern, String description, List<String> operations) {
            this.id = id;
            this.method = method;
            this.pattern = pattern;
            this.description = description;
            this.operations = operations;
        }

        public Integer getId() { return id; }
        public String getMethod() { return method; }
        public String getPattern() { return pattern; }
        public String getDescription() { return description; }
        public List<String> getOperations() { return operations; }
    }

    /**
     * 工具能力描述，用于前端展示。
     *
     * <p>使用普通静态内部类而非 record，避免 JDK 25 编译的 record 字节码在运行时
     * 触发 {@link NoSuchMethodError}。</p>
     *
     * @param toolName      工具名称（从 pattern 生成）
     * @param description   接口描述
     * @param usageExample  使用示例（告诉用户如何对 AI 说）
     * @param method        HTTP 方法
     * @param pattern       接口路径
     * @param category      分类
     */
    public static final class ToolDescription {
        private final String toolName;
        private final String description;
        private final String usageExample;
        private final String method;
        private final String pattern;
        private final String category;

        public ToolDescription(String toolName, String description, String usageExample,
                               String method, String pattern, String category) {
            this.toolName = toolName;
            this.description = description;
            this.usageExample = usageExample;
            this.method = method;
            this.pattern = pattern;
            this.category = category;
        }

        public String getToolName() { return toolName; }
        public String getDescription() { return description; }
        public String getUsageExample() { return usageExample; }
        public String getMethod() { return method; }
        public String getPattern() { return pattern; }
        public String getCategory() { return category; }
    }
}
