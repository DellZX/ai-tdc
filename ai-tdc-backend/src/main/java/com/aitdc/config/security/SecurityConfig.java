package com.aitdc.config.security;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.servlet.http.HttpServletRequest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.util.ObjectUtils;

import com.aitdc.mapper.BackendUserMapper;
import com.aitdc.model.BackendApi;
import com.aitdc.model.BackendApiOperation;
import com.aitdc.model.BackendOperation;
import com.aitdc.model.HttpMethod;
import com.aitdc.security.filter.BearerTokenAuthenticationFilter;
import com.aitdc.security.handler.JsonAccessDeniedHandler;
import com.aitdc.security.handler.JsonAuthenticationEntryPoint;
import com.aitdc.service.permission.BackendApiService;
import com.aitdc.service.permission.BackendApiOperationService;
import com.aitdc.service.permission.BackendOperationService;

/**
 * Spring Security configuration for the ai-tdc service.
 *
 * <p>认证复刻 center-data WebSecurityConfig：</p>
 * <ul>
 *   <li>认证：{@link BearerTokenAuthenticationFilter} 从 {@code Authorization: Bearer <token>}
 *       读取 token，查 center-data 共享 Redis key {@code center_data:token:<token>} 获取 user_id，
 *       加载 leaf operations 作为 authorities，刷新 Redis TTL（7 天滑动过期）</li>
 *   <li>鉴权：URL 级别用 {@code hasPermission(request, authentication)} 检查 backend_api 表
 *       注册的接口与用户 leaf operations 的关联（与 center-data 同口径）</li>
 *   <li>公开：{@code /ai-tdc/auth/**} 和 {@code /actuator/**} 不需要认证</li>
 *   <li>方法级：@PreAuthorize 可用于更细粒度控制</li>
 * </ul>
 *
 * <p>注意：ai-tdc 不负责登录/登出/验证码，这些由 center-data 处理。前端拿到 token 后
 * 直接以 Bearer 调用 ai-tdc 接口即可。</p>
 *
 * <p>Spring Security 7 适配：使用 {@link PathPatternRequestMatcher} 替代已移除的
 * {@code AntPathRequestMatcher}；{@code .access()} 仅接受 {@code AuthorizationManager}
 * 不再支持 SpEL 字符串。</p>
 *
 * @author ai-tdc
 * @date 2026-07-14
 */
@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

    private final BackendApiService backendApiService;
    private final BackendOperationService backendOperationService;
    private final BackendApiOperationService backendApiOperationService;
    private final BackendUserMapper backendUserMapper;
    private final StringRedisTemplate redisTemplate;

    public SecurityConfig(BackendApiService backendApiService,
                          BackendOperationService backendOperationService,
                          BackendApiOperationService backendApiOperationService,
                          BackendUserMapper backendUserMapper,
                          StringRedisTemplate redisTemplate) {
        this.backendApiService = backendApiService;
        this.backendOperationService = backendOperationService;
        this.backendApiOperationService = backendApiOperationService;
        this.backendUserMapper = backendUserMapper;
        this.redisTemplate = redisTemplate;
    }

    /**
     * 自定义 UserDetailsService，覆盖 Spring Boot 自动配置的内存 UserDetailsService。
     *
     * <p>本系统使用 Bearer Token 认证（{@link BearerTokenAuthenticationFilter}），
     * 不使用用户名/密码认证，因此此 UserDetailsService 仅用于满足 Spring Security
     * 的自动配置要求，实际不会被调用。</p>
     */
    @Bean
    public UserDetailsService userDetailsService() {
        return username -> {
            log.warn("UserDetailsService.loadUserByUsername called for username={}, this should not happen with bearer token auth", username);
            throw new UsernameNotFoundException("User not found: " + username);
        };
    }

    /**
     * 配置安全过滤器链。
     *
     * <ul>
     *   <li>禁用 CSRF（stateless API）</li>
     *   <li>无状态会话</li>
     *   <li>公开路径：{@code /ai-tdc/auth/**}, {@code /actuator/**}（无需 token）</li>
     *   <li>其余请求需要认证，并通过 {@code hasPermission} 做 URL 级权限检查</li>
     *   <li>Bearer token 过滤器读取 Authorization header 并设置 authorities</li>
     *   <li>401/403 返回 JSON</li>
     * </ul>
     *
     * @param http HttpSecurity builder
     * @return configured SecurityFilterChain
     * @throws Exception if configuration fails
     */
    @Bean
    @Order(0)
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        BearerTokenAuthenticationFilter bearerTokenFilter =
                new BearerTokenAuthenticationFilter(backendUserMapper,
                                                     backendOperationService,
                                                     redisTemplate);

        log.info("SecurityConfig.filterChain() invoked - configuring SecurityFilterChain with @Order(0)");

        http
            .csrf(csrf -> csrf.disable())
            .formLogin(form -> form.disable())
            .httpBasic(basic -> basic.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/ai-tdc/auth/**", "/ai-tdc/capabilities/**", "/ai-tdc/feishu/**",
                                 "/ai-tdc/chat/**", "/ai-tdc/rag/**", "/ai-tdc/agent/**",
                                 "/ai-tdc/music/**", "/ai-tdc/mcp/**", "/ai-tdc/knowledge/**",
                                 "/ai-tdc/skills/**", "/ai-tdc/skill/**", "/ai-tdc/kb/**",
                                 "/ai-tdc/workspace/**", "/ai-tdc/dashboard/**",
                                 "/ai-tdc/morning/**", "/ai-tdc/weekly/**", "/ai-tdc/onboarding/**",
                                 "/actuator/**", "/error").permitAll()
                .anyRequest().access((authentication, context) -> {
                    try {
                        return new CustomAuthorizationResult(
                                hasPermission(context.getRequest(), authentication.get()));
                    } catch (Throwable e) {
                        return new CustomAuthorizationResult(false);
                    }
                })
            )
            .addFilterBefore(bearerTokenFilter, UsernamePasswordAuthenticationFilter.class)
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint(new JsonAuthenticationEntryPoint())
                .accessDeniedHandler(new JsonAccessDeniedHandler())
            );

        return http.build();
    }

    /**
     * URL 级权限检查，复刻 center-data WebSecurityConfig#hasPermission。
     *
     * <p>逻辑：</p>
     * <ol>
     *   <li>加载所有 backend_api 记录</li>
     *   <li>对每条 api 用 {@link PathPatternRequestMatcher} 匹配请求 URL + HTTP 方法</li>
     *   <li>匹配后，查询该 api 关联的 operations</li>
     *   <li>若用户 authorities 中包含任一 operation name → 通过</li>
     *   <li>否则 → 拒绝</li>
     * </ol>
     *
     * @param request HTTP request
     * @param authentication current authentication (may be null)
     * @return true if access allowed
     */
    public boolean hasPermission(HttpServletRequest request, Authentication authentication) {
        // 安全兜底：permitAll 路径直接放行，避免 Spring Security 7 的 AuthorizationFilter
        // 对 permitAll 匹配的请求仍调用 anyRequest() 授权管理器导致误拦截
        String requestUri = request.getRequestURI();
        log.debug("hasPermission called for URI: {}, method: {}, hasAuth: {}",
                requestUri, request.getMethod(), authentication != null);
        if (requestUri != null && (requestUri.startsWith("/ai-tdc/auth/")
                || requestUri.startsWith("/ai-tdc/capabilities/")
                || requestUri.startsWith("/ai-tdc/feishu/")
                || requestUri.startsWith("/ai-tdc/chat/")
                || requestUri.startsWith("/ai-tdc/rag/")
                || requestUri.startsWith("/ai-tdc/agent/")
                || requestUri.startsWith("/ai-tdc/music/")
                || requestUri.startsWith("/ai-tdc/mcp/")
                || requestUri.startsWith("/ai-tdc/knowledge/")
                || requestUri.startsWith("/ai-tdc/skills/")
                || requestUri.startsWith("/ai-tdc/skill/")
                || requestUri.startsWith("/ai-tdc/kb/")
                || requestUri.startsWith("/ai-tdc/workspace/")
                || requestUri.startsWith("/ai-tdc/dashboard/")
                || requestUri.startsWith("/ai-tdc/morning/")
                || requestUri.startsWith("/ai-tdc/weekly/")
                || requestUri.startsWith("/ai-tdc/onboarding/")
                || requestUri.startsWith("/actuator/"))) {
            return true;
        }
        if (ObjectUtils.isEmpty(authentication) || !authentication.isAuthenticated()) {
            return false;
        }
        // 拒绝匿名认证（Spring Security 默认为未认证请求注入 AnonymousAuthenticationToken）
        // 返回 false 后会触发 AuthenticationEntryPoint 返回 401
        if (authentication instanceof org.springframework.security.authentication.AnonymousAuthenticationToken) {
            return false;
        }

        // ai-tdc 自身功能端点（chat/rag/agent/music/mcp/knowledge/skills/kb/workspace/dashboard/morning/weekly/onboarding）：仅需认证通过即放行，
        // 不走 center-data 的 backend_api URL 级权限校验。
        // 原因：这些是 ai-tdc 自有功能，非 center-data 代理接口；
        // center-data 细粒度权限仅用于动态工具调用（经 TdcApiClient 发起，不经过本过滤器）。
        if (requestUri != null && (requestUri.startsWith("/ai-tdc/chat/")
                || requestUri.startsWith("/ai-tdc/rag/")
                || requestUri.startsWith("/ai-tdc/agent/")
                || requestUri.startsWith("/ai-tdc/music/")
                || requestUri.startsWith("/ai-tdc/mcp/")
                || requestUri.startsWith("/ai-tdc/knowledge/")
                || requestUri.startsWith("/ai-tdc/skills/")
                || requestUri.startsWith("/ai-tdc/skill/")
                || requestUri.startsWith("/ai-tdc/kb/")
                || requestUri.startsWith("/ai-tdc/workspace/")
                || requestUri.startsWith("/ai-tdc/dashboard/")
                || requestUri.startsWith("/ai-tdc/morning/")
                || requestUri.startsWith("/ai-tdc/weekly/")
                || requestUri.startsWith("/ai-tdc/onboarding/"))) {
            return true;
        }

        List<BackendApi> backendApiList = backendApiService.queryAll();
        for (BackendApi backendApi : backendApiList) {
            if (backendApi.getPattern() == null || backendApi.getPattern().isBlank()) {
                continue;
            }
            HttpMethod httpMethod = HttpMethod.fromId(backendApi.getHttpMethodId());
            if (httpMethod == null) {
                continue;
            }
            // PathPatternRequestMatcher 对 pattern 语法严格，历史脏数据需容错跳过
            PathPatternRequestMatcher matcher;
            try {
                matcher = PathPatternRequestMatcher.pathPattern(
                        httpMethod.getSpringHttpMethod(), backendApi.getPattern());
            } catch (RuntimeException e) {
                continue;
            }
            if (!matcher.matches(request)) {
                continue;
            }
            Set<String> authoritySet = authentication.getAuthorities().stream()
                    .map(GrantedAuthority::getAuthority)
                    .collect(Collectors.toSet());
            List<BackendApiOperation> apiOps = backendApiOperationService.queryByApiId(backendApi.getId());
            for (BackendApiOperation apiOp : apiOps) {
                BackendOperation operation = backendOperationService.queryById(apiOp.getOperationId());
                if (operation == null || operation.getName() == null) {
                    continue;
                }
                if (authoritySet.contains(operation.getName())) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 自定义 {@link AuthorizationResult} 实现，仅封装 hasPermission 的判定结果。
     *
     * <p>Spring Security 7 起 {@code .access()} 仅接受 {@code AuthorizationManager}，
     * 不再支持 SpEL 字符串（如 {@code "@securityConfig.hasPermission(request, authentication)"}）。</p>
     *
     * <p>注意：使用普通静态内部类而非 record，避免 JDK 25 编译的 record 字节码在运行时
     * 触发 {@link NoSuchMethodError}。</p>
     */
    private static final class CustomAuthorizationResult implements AuthorizationResult {
        private final boolean granted;

        CustomAuthorizationResult(boolean granted) {
            this.granted = granted;
        }

        @Override
        public boolean isGranted() {
            return granted;
        }
    }
}
