package com.aitdc.controller.auth;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.mapper.BackendUserMapper;
import com.aitdc.model.BackendUser;

/**
 * 本地认证 Controller（不再代理调用 center-data）。
 *
 * <p>背景：center-data 的邮箱验证码登录链路（EmailCaptchaAuthenticationProvider +
 * LoginAuthenticationFilter + Sentinel Redis 共享）依赖较多，本地联调易踩坑。
 * 为加速验证，ai-tdc 改为自实现一套极简登录：</p>
 * <ol>
 *   <li>前端提交 {@code {username, password}}</li>
 *   <li>后端校验 password == 配置的 {@code ai-tdc.auth.local-password}</li>
 *   <li>用户名通过 {@link BackendUserMapper#selectByUsername} 查 backend_user 表
 *       （username 字段在 center-data 中存的是完整邮箱，如 {@code fanzongxuan@taihe.com}）</li>
 *   <li>校验通过后生成 UUID 作为 token，写入 Redis key {@code center_data:token:<token>}，
 *       value 为 user_id，TTL 7 天 —— 这与 center-data BackendUserServiceImpl#generateCredentials
 *       写入的 key 完全一致，因此 {@link com.aitdc.security.filter.BearerTokenAuthenticationFilter}
 *       无需任何改动即可识别本服务签发的 token</li>
 *   <li>用户名未带 @ 时自动拼接默认后缀，方便前端只输入前缀</li>
 * </ol>
 *
 * <p>不再提供 /send-captcha：本地密码登录无需验证码。</p>
 *
 * @author ai-tdc
 * @date 2026-07-15
 */
@RestController
@RequestMapping("/ai-tdc/auth")
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    /** Redis token key 前缀，与 center-data Redisson NameMapper 添加的前缀保持一致。 */
    private static final String TOKEN_KEY_PREFIX = "center_data:token:";

    /** Token TTL，与 center-data BackendUserServiceImpl#generateCredentials 保持一致。 */
    private static final Duration TOKEN_TTL = Duration.ofDays(7);

    private final BackendUserMapper backendUserMapper;
    private final StringRedisTemplate redisTemplate;

    @Value("${ai-tdc.auth.local-password:REDACTED_LOCAL_PASSWORD}")
    private String localPassword;

    @Value("${ai-tdc.auth.default-email-suffix:@taihe.com}")
    private String defaultEmailSuffix;

    public AuthController(BackendUserMapper backendUserMapper,
                          StringRedisTemplate redisTemplate) {
        this.backendUserMapper = backendUserMapper;
        this.redisTemplate = redisTemplate;
    }

    /**
     * 本地密码登录。
     *
     * <p>请求体：{@code {"username":"fanzongxuan@taihe.com","password":"REDACTED_LOCAL_PASSWORD"}}。
     * username 字段也支持仅前缀（如 {@code fanzongxuan}），后端会自动拼接默认邮箱后缀。</p>
     *
     * @param request 登录请求
     * @return 200 + {@code {"accessToken":"<uuid>"}} 成功；401 用户名或密码错误；503 Redis 不可达
     */
    @PostMapping("/login")
    public ResponseEntity<Object> login(@RequestBody Map<String, String> request) {
        String username = request.get("username");
        String password = request.get("password");
        if (!StringUtils.hasText(username) || !StringUtils.hasText(password)) {
            return ResponseEntity.badRequest().body(Map.of("message", "用户名和密码不能为空"));
        }

        // 校验本地固定密码
        if (!localPassword.equals(password)) {
            log.warn("Login failed: wrong password for username={}", username);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("message", "用户名或密码错误"));
        }

        // 用户名归一化为完整邮箱
        String email = normalizeEmail(username);
        BackendUser user;
        try {
            user = backendUserMapper.selectByUsername(email);
        } catch (Exception e) {
            log.error("Query backend_user failed for username={}", email, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("message", "用户查询失败: " + e.getMessage()));
        }
        if (user == null || !Boolean.TRUE.equals(user.getEnabled())) {
            log.warn("Login failed: user not found or disabled, username={}", email);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("message", "用户不存在或已禁用，请先在 center-data 登录一次以创建账号"));
        }

        // 生成 token 并写入 Redis（key 格式与 center-data 完全一致）
        String token = UUID.randomUUID().toString().replace("-", "");
        String redisKey = TOKEN_KEY_PREFIX + token;
        try {
            redisTemplate.opsForValue().set(redisKey, String.valueOf(user.getId()), TOKEN_TTL);
        } catch (Exception e) {
            log.error("Write Redis token failed for user={}", user.getId(), e);
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("message", "登录服务暂不可用，请稍后重试"));
        }

        log.info("Local login success: username={}, userId={}, token={}...", email, user.getId(),
                token.substring(0, Math.min(8, token.length())));
        return ResponseEntity.ok(new LoginResult(token));
    }

    /**
     * 将用户名归一化为完整邮箱。
     *
     * <p>支持两种输入：</p>
     * <ul>
     *   <li>完整邮箱：{@code fanzongxuan@taihe.com} —— 原样返回</li>
     *   <li>仅前缀：{@code fanzongxuan} —— 拼接默认后缀 {@link #defaultEmailSuffix}</li>
     * </ul>
     *
     * @param username 原始用户名输入
     * @return 归一化后的完整邮箱
     */
    private String normalizeEmail(String username) {
        if (username.contains("@")) {
            return username;
        }
        return username + defaultEmailSuffix;
    }

    /**
     * 登录成功响应。
     *
     * <p>使用静态内部类而非 record，避免 JDK 25 编译的 record 字节码在运行时
     * 触发 {@link NoSuchMethodError}（详见 prior session 教训）。</p>
     */
    public static final class LoginResult {
        private final String accessToken;

        public LoginResult(String accessToken) {
            this.accessToken = accessToken;
        }

        public String getAccessToken() {
            return accessToken;
        }
    }
}
