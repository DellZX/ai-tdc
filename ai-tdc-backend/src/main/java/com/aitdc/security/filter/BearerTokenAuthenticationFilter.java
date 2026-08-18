package com.aitdc.security.filter;

import java.io.IOException;
import java.time.Duration;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import com.aitdc.mapper.BackendUserMapper;
import com.aitdc.model.BackendUser;
import com.aitdc.service.permission.BackendOperationService;

/**
 * Bearer Token 认证过滤器，复刻 center-data 的 BearerTokenAuthenticationProvider 行为。
 *
 * <p>认证流程（一对一对照 center-data）：</p>
 * <ol>
 *   <li>从 {@code Authorization: Bearer <token>} header 读取 token</li>
 *   <li>查询 Redis key {@code token:<token>}，value 为 user_id
 *       （center-data BackendUserServiceImpl#getByCredentials）</li>
 *   <li>若 user_id 不存在 → 不设置认证，交由 Spring Security 触发 401</li>
 *   <li>加载 backend_user → 加载用户 leaf operations 作为 authorities</li>
 *   <li>刷新 Redis TTL 为 7 天（滑动过期，center-data BackendUserServiceImpl#expireCredentials）</li>
 * </ol>
 *
 * <p>本过滤器仅做"认证"（识别身份），URL 级权限检查在 {@code SecurityConfig.hasPermission} 中完成，
 * 与 center-data WebSecurityConfig 行为一致。</p>
 *
 * @author ai-tdc
 * @date 2026-07-14
 */
public class BearerTokenAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(BearerTokenAuthenticationFilter.class);

    /**
     * Redis token key 前缀。
     *
     * <p>center-data 使用 Redisson NameMapper 添加 {@code center_data:} 前缀到所有 key。
     * 当 BackendUserServiceImpl 调用 {@code redissonClient.getBucket("token:" + credentials)} 时，
     * 实际 Redis key 为 {@code center_data:token:<token>}。
     * ai-tdc 使用 Lettuce（无 NameMapper），需手动拼接完整前缀。</p>
     */
    private static final String TOKEN_KEY_PREFIX = "center_data:token:";

    /** Bearer scheme，RFC 6750。 */
    private static final String BEARER_SCHEME = "Bearer";

    /** Token TTL，与 center-data BackendUserServiceImpl#generateCredentials 保持一致。 */
    private static final Duration TOKEN_TTL = Duration.ofDays(7);

    private final BackendUserMapper backendUserMapper;
    private final BackendOperationService backendOperationService;
    private final StringRedisTemplate stringRedisTemplate;

    public BearerTokenAuthenticationFilter(BackendUserMapper backendUserMapper,
                                            BackendOperationService backendOperationService,
                                            StringRedisTemplate stringRedisTemplate) {
        this.backendUserMapper = backendUserMapper;
        this.backendOperationService = backendOperationService;
        this.stringRedisTemplate = stringRedisTemplate;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        try {
            String token = resolveBearerToken(request);
            // 降为 debug:是否解析到 token 属于调试信息,生产环境无需在 info 级别输出
            log.debug("BearerTokenAuthenticationFilter: URI={}, token resolved={}", request.getRequestURI(), token != null ? "yes" : "no");
            if (token == null) {
                filterChain.doFilter(request, response);
                return;
            }

            // 已有认证则跳过（避免覆盖）
            if (SecurityContextHolder.getContext().getAuthentication() != null) {
                filterChain.doFilter(request, response);
                return;
            }

            // 查 Redis 获取 user_id（center-data BackendUserServiceImpl#getByCredentials）
            String redisKey = TOKEN_KEY_PREFIX + token;
            // redisKey 包含完整 token,直接打印等同于泄露 token;降为 debug 并对 key 做脱敏处理
            log.debug("BearerTokenAuthenticationFilter: looking up redis key = {}", maskKey(redisKey));
            String userIdStr = stringRedisTemplate.opsForValue().get(redisKey);
            // userIdStr 为认证用户标识,属于敏感信息;降为 debug 避免生产环境暴露
            log.debug("BearerTokenAuthenticationFilter: userIdStr = {}", userIdStr);
            if (!StringUtils.hasText(userIdStr)) {
                filterChain.doFilter(request, response);
                return;
            }

            Integer userId;
            try {
                userId = Integer.valueOf(userIdStr);
            } catch (NumberFormatException e) {
                filterChain.doFilter(request, response);
                return;
            }

            BackendUser user = backendUserMapper.selectById(userId);
            if (user == null || !Boolean.TRUE.equals(user.getEnabled())) {
                filterChain.doFilter(request, response);
                return;
            }

            // 加载 leaf operations 作为 authorities（center-data 同口径逻辑）
            // 本地开发环境权限表可能不完整，加载失败时降级为空权限列表（不影响认证身份）
            List<SimpleGrantedAuthority> authorities;
            try {
                authorities = backendOperationService
                        .queryAuthorityNamesByUserId(userId).stream()
                        .map(SimpleGrantedAuthority::new)
                        .toList();
            } catch (Exception e) {
                // 此 warn 为降级提示,userId 保留(非 token 本身),用于定位权限加载失败用户
                log.warn("BearerTokenAuthenticationFilter: failed to load authorities for userId={}, fallback to empty: {}", userId, e.getMessage());
                authorities = List.of();
            }

            // principal = BackendUser，credentials = null，已认证
            UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(user, null, authorities);
            authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
            SecurityContextHolder.getContext().setAuthentication(authentication);

            // 滑动过期：每次使用 token 后刷新 TTL 为 7 天
            // （center-data BackendUserServiceImpl#expireCredentials）
            stringRedisTemplate.expire(redisKey, TOKEN_TTL);

            filterChain.doFilter(request, response);
        } catch (Exception e) {
            log.error("BearerTokenAuthenticationFilter unexpected error: URI={}, error={}: {}",
                request.getRequestURI(), e.getClass().getSimpleName(), e.getMessage(), e);
            // 认证失败时继续过滤器链，交由 Spring Security 处理 401
            filterChain.doFilter(request, response);
        }
    }

    /**
     * 从 Authorization header 解析 Bearer token。
     *
     * <p>遵循 RFC 6750：scheme 大小写不敏感，token 与 scheme 间用单个空格分隔。</p>
     *
     * @param request HTTP request
     * @return token string, or null if absent or malformed
     */
    private String resolveBearerToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (!StringUtils.hasText(header)) {
            return null;
        }
        String[] parts = header.split(" ", 2);
        if (parts.length != 2) {
            return null;
        }
        if (!BEARER_SCHEME.equalsIgnoreCase(parts[0])) {
            return null;
        }
        String token = parts[1].trim();
        return token.isEmpty() ? null : token;
    }

    /**
     * 对 redis key(包含 token)做脱敏处理,仅保留前 8 位与后 4 位,中间以 ... 占位。
     *
     * <p>redis key 形如 {@code center_data:token:<token>},直接打印会暴露完整 token,
     * 按日志安全规约("日志中敏感信息脱敏")对 token 部分做掩码处理。</p>
     *
     * @param key 原始 redis key
     * @return 脱敏后的字符串;长度不足或为 null 时返回 "***"
     */
    private static String maskKey(String key) {
        if (key == null || key.length() <= 12) {
            return "***";
        }
        return key.substring(0, 8) + "..." + key.substring(key.length() - 4);
    }
}
