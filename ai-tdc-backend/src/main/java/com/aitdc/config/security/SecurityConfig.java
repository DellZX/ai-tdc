package com.aitdc.config.security;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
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
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final BackendApiService backendApiService;
    private final BackendOperationService backendOperationService;
    private final BackendApiOperationService backendApiOperationService;
    private final BackendUserMapper backendUserMapper;
    private final StringRedisTemplate tdcRedisTemplate;

    public SecurityConfig(BackendApiService backendApiService,
                          BackendOperationService backendOperationService,
                          BackendApiOperationService backendApiOperationService,
                          BackendUserMapper backendUserMapper,
                          @Qualifier("tdcStringRedisTemplate") StringRedisTemplate tdcRedisTemplate) {
        this.backendApiService = backendApiService;
        this.backendOperationService = backendOperationService;
        this.backendApiOperationService = backendApiOperationService;
        this.backendUserMapper = backendUserMapper;
        this.tdcRedisTemplate = tdcRedisTemplate;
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
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        BearerTokenAuthenticationFilter bearerTokenFilter =
                new BearerTokenAuthenticationFilter(backendUserMapper,
                                                     backendOperationService,
                                                     tdcRedisTemplate);

        http
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/ai-tdc/auth/**", "/ai-tdc/capabilities/**", "/ai-tdc/feishu/**", "/actuator/**").permitAll()
                .anyRequest().access((authentication, context) -> {
                    try {
                        return new CustomAuthorizationResult(
                                hasPermission(context.getRequest(), authentication.get()));
                    } catch (Exception e) {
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
        if (ObjectUtils.isEmpty(authentication) || !authentication.isAuthenticated()) {
            return false;
        }
        // 拒绝匿名认证（Spring Security 默认为未认证请求注入 AnonymousAuthenticationToken）
        // 返回 false 后会触发 AuthenticationEntryPoint 返回 401
        if (authentication instanceof org.springframework.security.authentication.AnonymousAuthenticationToken) {
            return false;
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
     */
    private record CustomAuthorizationResult(boolean granted) implements AuthorizationResult {
        @Override
        public boolean isGranted() {
            return granted;
        }
    }
}
