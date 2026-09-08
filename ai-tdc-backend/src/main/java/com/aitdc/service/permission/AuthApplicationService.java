package com.aitdc.service.permission;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import com.aitdc.client.CenterDataServiceLocator;
import com.aitdc.dto.AuthActionResult;
import com.aitdc.mapper.BackendUserMapper;
import com.aitdc.model.BackendUser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@Service
public class AuthApplicationService {

    private static final Logger log = LoggerFactory.getLogger(AuthApplicationService.class);
    private static final String TOKEN_KEY_PREFIX = "center_data:token:";
    private static final String TOKEN_EMAIL_KEY_PREFIX = "ai-tdc:token-email:";
    private static final Duration TOKEN_TTL = Duration.ofDays(7);
    private static final String EMAIL_SUFFIX = "@taihe.com";

    private final BackendUserMapper backendUserMapper;
    private final StringRedisTemplate redisTemplate;
    private final StringRedisTemplate tdcRedisTemplate;
    private final RestClient tdcRestClient;
    private final CenterDataServiceLocator serviceLocator;
    private final ObjectMapper objectMapper;

    @Value("${ai-tdc.auth.local-password:REDACTED_LOCAL_PASSWORD}")
    private String localPassword;

    /**
     * 本地固定密码登录开关,生产环境必须在 Nacos 配置中关闭(false),
     * 登录口径统一走 center-data 签发的 token.
     */
    @Value("${ai-tdc.auth.local-login-enabled:true}")
    private boolean localLoginEnabled;

    public AuthApplicationService(BackendUserMapper backendUserMapper,
                                  StringRedisTemplate redisTemplate,
                                  @Qualifier("tdcStringRedisTemplate") StringRedisTemplate tdcRedisTemplate,
                                  @Qualifier("tdcRestClient") RestClient tdcRestClient,
                                  CenterDataServiceLocator serviceLocator) {
        this.backendUserMapper = backendUserMapper;
        this.redisTemplate = redisTemplate;
        this.tdcRedisTemplate = tdcRedisTemplate;
        this.tdcRestClient = tdcRestClient;
        this.serviceLocator = serviceLocator;
        this.objectMapper = new ObjectMapper();
    }

    public AuthActionResult localLogin(String email, String password) {
        try {
            // 生产环境关闭本地登录后直接拒绝,只认 center-data 签发的 token
            if (!localLoginEnabled) {
                log.warn("Local login is disabled, rejected email={}", email);
                return unauthorized("本地登录已禁用,请使用 center-data 登录");
            }

            String normalizedEmail = normalizeEmail(email);
            if (!isTaiheEmail(normalizedEmail)) {
                return badRequest("邮箱后缀必须是 " + EMAIL_SUFFIX);
            }
            if (!localPassword.equals(password)) {
                log.warn("Local login password mismatch for email={}", normalizedEmail);
                return unauthorized("密码错误");
            }

            BackendUser user = backendUserMapper.selectByUsername(normalizedEmail);
            if (user == null || !Boolean.TRUE.equals(user.getEnabled())) {
                log.warn("Local login user not found or disabled: {}", normalizedEmail);
                return unauthorized("用户不存在或已禁用");
            }

            String accessToken = UUID.randomUUID().toString().replace("-", "");
            writeLocalToken(user.getId(), accessToken, normalizedEmail);
            writeSharedToken(user.getId(), accessToken);

            log.info("Local login success: email={}, userId={}", normalizedEmail, user.getId());
            return ok(Map.of("accessToken", accessToken));
        } catch (Exception error) {
            log.error("Local login unexpected error: {}", error.getMessage(), error);
            return serverError("登录失败: " + error.getClass().getSimpleName() + ": " + error.getMessage());
        }
    }

    public AuthActionResult sendCaptcha(String email) {
        String normalizedEmail = normalizeEmail(email);
        if (!isTaiheEmail(normalizedEmail)) {
            return badRequest("邮箱后缀必须是 " + EMAIL_SUFFIX);
        }
        try {
            String response = tdcRestClient.get()
                .uri(serviceLocator.getBaseUrl() + "/backend/user/email-captcha?email=" + normalizedEmail)
                .retrieve()
                .body(String.class);

            JsonNode root = objectMapper.readTree(response);
            if (root.path("code").asInt(-1) == 0) {
                return ok(Map.of("message", "验证码发送成功"));
            }
            return badRequest(root.path("msg").asText("发送失败"));
        } catch (Exception error) {
            log.error("Send email captcha failed for email={}", normalizedEmail, error);
            return serverError("验证码发送失败: " + error.getMessage());
        }
    }

    public AuthActionResult login(String email, String captcha) {
        String normalizedEmail = normalizeEmail(email);
        if (!isTaiheEmail(normalizedEmail)) {
            return badRequest("邮箱后缀必须是 " + EMAIL_SUFFIX);
        }

        try {
            String response = tdcRestClient.post()
                .uri(serviceLocator.getBaseUrl() + "/backend/login")
                .body(Map.of(
                    "type", "email",
                    "email", normalizedEmail,
                    "captcha", captcha
                ))
                .retrieve()
                .body(String.class);

            JsonNode root = objectMapper.readTree(response);
            if (root.path("code").asInt(-1) != 0) {
                String message = root.path("msg").asText("登录失败");
                log.warn("TDC login failed for email={}, msg={}", normalizedEmail, message);
                return unauthorized(message);
            }

            String accessToken = root.path("data").path("access_token").asText();
            if (accessToken == null || accessToken.isBlank()) {
                return serverError("TDC 未返回 token");
            }

            BackendUser user = backendUserMapper.selectByUsername(normalizedEmail);
            Integer userId = user == null ? 0 : user.getId();
            try {
                redisTemplate.opsForValue().set(TOKEN_KEY_PREFIX + accessToken, String.valueOf(userId), TOKEN_TTL);
            } catch (Exception error) {
                log.warn("Write token to local Redis failed for user={}", userId, error);
            }

            log.info("TDC login success: email={}, userId={}, token={}...",
                normalizedEmail, userId, accessToken.substring(0, Math.min(8, accessToken.length())));
            return ok(Map.of("accessToken", accessToken));
        } catch (Exception error) {
            log.error("TDC login exception for email={}", normalizedEmail, error);
            return serverError("登录失败: " + error.getMessage());
        }
    }

    private void writeLocalToken(Integer userId, String accessToken, String email) {
        String redisKey = TOKEN_KEY_PREFIX + accessToken;
        String emailKey = TOKEN_EMAIL_KEY_PREFIX + accessToken;
        String userIdStr = String.valueOf(userId);
        try {
            redisTemplate.opsForValue().set(redisKey, userIdStr, TOKEN_TTL);
            log.info("Token written to local Redis for user={}", userId);
        } catch (Exception error) {
            log.error("Write token to local Redis failed for user={}", userId, error);
        }
        try {
            redisTemplate.opsForValue().set(emailKey, email, TOKEN_TTL);
            log.info("User email written to local Redis for token={}", accessToken.substring(0, 8));
        } catch (Exception error) {
            log.error("Write user email to local Redis failed: {}", error.getMessage());
        }
    }

    private void writeSharedToken(Integer userId, String accessToken) {
        try {
            tdcRedisTemplate.opsForValue().set(TOKEN_KEY_PREFIX + accessToken, String.valueOf(userId), TOKEN_TTL);
            log.info("Token written to TDC shared Redis for user={}", userId);
        } catch (Exception error) {
            log.warn("Write token to TDC shared Redis failed for user={}: {}", userId, error.getMessage());
        }
    }

    private String normalizeEmail(String email) {
        if (email == null) {
            return "";
        }
        String normalizedEmail = email;
        if (!normalizedEmail.contains("@")) {
            normalizedEmail = normalizedEmail + EMAIL_SUFFIX;
        }
        return normalizedEmail;
    }

    private boolean isTaiheEmail(String email) {
        return email != null && email.endsWith(EMAIL_SUFFIX);
    }

    private AuthActionResult ok(Map<String, Object> body) {
        return new AuthActionResult(HttpStatus.OK, body);
    }

    private AuthActionResult badRequest(String message) {
        return new AuthActionResult(HttpStatus.BAD_REQUEST, Map.of("message", message));
    }

    private AuthActionResult unauthorized(String message) {
        return new AuthActionResult(HttpStatus.UNAUTHORIZED, Map.of("message", message));
    }

    private AuthActionResult serverError(String message) {
        return new AuthActionResult(HttpStatus.INTERNAL_SERVER_ERROR, Map.of("message", message));
    }
}
