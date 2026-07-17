package com.aitdc.controller.auth;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

import com.aitdc.mapper.BackendUserMapper;
import com.aitdc.model.BackendUser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 认证 Controller —— 支持本地密码登录和 TDC 验证码登录。
 *
 * <p>本地密码登录：校验固定密码 + 用户名查询 backend_user 表，生成 token
 * 同时写入本地 Redis 和 TDC 共享 Redis（Sentinel），确保 ai-tdc 认证过滤器和
 * TDC 业务接口都能识别 token。</p>
 *
 * <p>验证码登录：代理 TDC /backend/login，拿到 TDC 官方签发的 token。</p>
 *
 * @author ai-tdc
 * @date 2026-07-16
 */
@RestController
@RequestMapping("/ai-tdc/auth")
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    private static final String TOKEN_KEY_PREFIX = "center_data:token:";
    private static final String TOKEN_EMAIL_KEY_PREFIX = "ai-tdc:token-email:";
    private static final Duration TOKEN_TTL = Duration.ofDays(7);
    private static final String EMAIL_SUFFIX = "@taihe.com";

    private final BackendUserMapper backendUserMapper;
    private final StringRedisTemplate redisTemplate;
    private final StringRedisTemplate tdcRedisTemplate;
    private final RestClient tdcRestClient;
    private final ObjectMapper objectMapper;

    @Value("${ai-tdc.auth.local-password:REDACTED_LOCAL_PASSWORD}")
    private String localPassword;

    public AuthController(BackendUserMapper backendUserMapper,
                          StringRedisTemplate redisTemplate,
                          @Qualifier("tdcStringRedisTemplate") StringRedisTemplate tdcRedisTemplate,
                          @Qualifier("tdcRestClient") RestClient tdcRestClient) {
        this.backendUserMapper = backendUserMapper;
        this.redisTemplate = redisTemplate;
        this.tdcRedisTemplate = tdcRedisTemplate;
        this.tdcRestClient = tdcRestClient;
        this.objectMapper = new ObjectMapper();
    }

    /**
     * 本地密码登录 —— 校验固定密码，生成 token 写入双 Redis。
     *
     * <p>请求体：{@code {"email":"fanzongxuan","password":"REDACTED_LOCAL_PASSWORD"}}</p>
     *
     * <p>email 字段如果不带 @taihe.com 后缀会自动补全。</p>
     *
     * @param request 登录请求
     * @return 200 + accessToken
     */
    @PostMapping("/local-login")
    public ResponseEntity<Object> localLogin(@RequestBody Map<String, String> request) {
        try {
            String email = request.get("email");
            String password = request.get("password");
            if (email == null || email.isBlank() || password == null || password.isBlank()) {
                return ResponseEntity.badRequest().body(Map.of("message", "邮箱和密码不能为空"));
            }

            // 自动补全邮箱后缀
            if (!email.contains("@")) {
                email = email + EMAIL_SUFFIX;
            }
            if (!email.endsWith(EMAIL_SUFFIX)) {
                return ResponseEntity.badRequest()
                    .body(Map.of("message", "邮箱后缀必须是 " + EMAIL_SUFFIX));
            }

            if (!localPassword.equals(password)) {
                log.warn("Local login password mismatch for email={}", email);
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "密码错误"));
            }

            BackendUser user = backendUserMapper.selectByUsername(email);
            if (user == null || !Boolean.TRUE.equals(user.getEnabled())) {
                log.warn("Local login user not found or disabled: {}", email);
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "用户不存在或已禁用"));
            }

            // 生成 token
            String accessToken = UUID.randomUUID().toString().replace("-", "");
            String redisKey = TOKEN_KEY_PREFIX + accessToken;
            String emailKey = TOKEN_EMAIL_KEY_PREFIX + accessToken;
            String userIdStr = String.valueOf(user.getId());

            // 写入本地 Redis（token -> userId）
            try {
                redisTemplate.opsForValue().set(redisKey, userIdStr, TOKEN_TTL);
                log.info("Token written to local Redis for user={}", user.getId());
            } catch (Exception e) {
                log.error("Write token to local Redis failed for user={}", user.getId(), e);
            }

            // 写入本地 Redis（token -> email），供工具调用时通过 X-User-Email 认证 TDC
            try {
                redisTemplate.opsForValue().set(emailKey, email, TOKEN_TTL);
                log.info("User email written to local Redis for token={}", accessToken.substring(0, 8));
            } catch (Exception e) {
                log.error("Write user email to local Redis failed: {}", e.getMessage());
            }

            // 写入 TDC 共享 Redis
            try {
                tdcRedisTemplate.opsForValue().set(redisKey, userIdStr, TOKEN_TTL);
                log.info("Token written to TDC shared Redis for user={}", user.getId());
            } catch (Exception e) {
                log.warn("Write token to TDC shared Redis failed for user={}: {}", user.getId(), e.getMessage());
            }

            log.info("Local login success: email={}, userId={}", email, user.getId());
            return ResponseEntity.ok(Map.of("accessToken", accessToken));
        } catch (Exception e) {
            log.error("Local login unexpected error: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("message", "登录失败: " + e.getClass().getSimpleName() + ": " + e.getMessage()));
        }
    }

    /**
     * 发送邮箱验证码 —— 代理 TDC /backend/user/email-captcha。
     */
    @PostMapping("/send-captcha")
    public ResponseEntity<Object> sendCaptcha(@RequestBody Map<String, String> request) {
        String email = request.get("email");
        if (email == null || email.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("message", "邮箱不能为空"));
        }
        if (!email.endsWith(EMAIL_SUFFIX)) {
            return ResponseEntity.badRequest()
                .body(Map.of("message", "邮箱后缀必须是 " + EMAIL_SUFFIX));
        }
        try {
            String response = tdcRestClient.get()
                .uri(uriBuilder -> uriBuilder
                    .path("/backend/user/email-captcha")
                    .queryParam("email", email)
                    .build())
                .retrieve()
                .onStatus(HttpStatusCode::isError, (req, resp) -> {})
                .body(String.class);

            JsonNode root = objectMapper.readTree(response);
            int code = root.path("code").asInt(-1);
            if (code == 0) {
                return ResponseEntity.ok(Map.of("message", "验证码发送成功"));
            } else {
                String msg = root.path("msg").asText("发送失败");
                return ResponseEntity.badRequest().body(Map.of("message", msg));
            }
        } catch (Exception e) {
            log.error("Send email captcha failed for email={}", email, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("message", "验证码发送失败: " + e.getMessage()));
        }
    }

    /**
     * 邮箱验证码登录 —— 代理 TDC /backend/login。
     *
     * <p>请求体：{@code {"email":"fanzongxuan@taihe.com","captcha":"123456"}}</p>
     *
     * @param request 登录请求
     * @return 200 + accessToken
     */
    @PostMapping("/login")
    public ResponseEntity<Object> login(@RequestBody Map<String, String> request) {
        String email = request.get("email");
        String captcha = request.get("captcha");
        if (email == null || email.isBlank() || captcha == null || captcha.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("message", "邮箱和验证码不能为空"));
        }
        if (!email.endsWith(EMAIL_SUFFIX)) {
            return ResponseEntity.badRequest()
                .body(Map.of("message", "邮箱后缀必须是 " + EMAIL_SUFFIX));
        }

        try {
            String response = tdcRestClient.post()
                .uri("/backend/login")
                .body(Map.of(
                    "type", "email",
                    "email", email,
                    "captcha", captcha
                ))
                .retrieve()
                .onStatus(HttpStatusCode::isError, (req, resp) -> {})
                .body(String.class);

            JsonNode root = objectMapper.readTree(response);
            int code = root.path("code").asInt(-1);
            if (code != 0) {
                String msg = root.path("msg").asText("登录失败");
                log.warn("TDC login failed for email={}, msg={}", email, msg);
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", msg));
            }

            String accessToken = root.path("data").path("access_token").asText();
            if (accessToken == null || accessToken.isBlank()) {
                return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("message", "TDC 未返回 token"));
            }

            BackendUser user = backendUserMapper.selectByUsername(email);
            if (user == null) {
                log.warn("Login success but user not found in backend_user: {}", email);
                user = new BackendUser();
                user.setId(0);
            }

            String redisKey = TOKEN_KEY_PREFIX + accessToken;
            try {
                redisTemplate.opsForValue().set(redisKey, String.valueOf(user.getId()), TOKEN_TTL);
            } catch (Exception e) {
                log.warn("Write token to local Redis failed for user={}", user.getId(), e);
            }

            log.info("TDC login success: email={}, userId={}, token={}...",
                email, user.getId(), accessToken.substring(0, Math.min(8, accessToken.length())));
            return ResponseEntity.ok(Map.of("accessToken", accessToken));

        } catch (Exception e) {
            log.error("TDC login exception for email={}", email, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("message", "登录失败: " + e.getMessage()));
        }
    }
}
