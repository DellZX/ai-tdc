package com.aitdc.controller.auth;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * 认证代理 Controller。
 *
 * <p>ai-tdc 作为微服务，代理调用 TDC 后端 (center-data) 的邮箱验证码登录接口。
 * 前端统一调用 /ai-tdc/auth/** 完成发送验证码与登录，由本类转发至 center-data。</p>
 *
 * <p>路径说明：</p>
 * <ul>
 *   <li>验证码接口：center-data 的 {@code /center-data/backend/user/email-captcha}（GET）</li>
 *   <li>登录接口：center-data 的 {@code /center-data/backend/login}（POST，由 Spring Security 的
 *       LoginAuthenticationFilter 拦截）</li>
 *   <li>两者均通过 {@code tdcRestClient}（已配置 baseUrl = tdc.api.base-url）以相对路径调用</li>
 * </ul>
 *
 * <p>注意:GET 请求使用 URI builder 模式传参,避免 URLEncoder + 字符串拼接导致百分号双重编码
 * (例如 %40 被二次编码为 %2540,使 center-data 收到非法邮箱触发 422)。</p>
 *
 * @author ai-tdc
 * @date 2026-07-14
 */
@RestController
@RequestMapping("/ai-tdc/auth")
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);
    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE =
            new ParameterizedTypeReference<>() {};

    private final RestClient restClient;

    public AuthController(RestClient tdcRestClient) {
        this.restClient = tdcRestClient;
    }

    /**
     * 发送邮箱验证码。代理调用 center-data 的 /backend/user/email-captcha (GET)。
     *
     * <p>使用 URI builder 的 queryParam 传参,由 RestClient 正确处理百分号编码,
     * 避免手动 URLEncoder + 字符串拼接导致的二次编码问题。</p>
     *
     * @param request 包含 email 字段
     */
    @PostMapping("/send-captcha")
    public ResponseEntity<Object> sendCaptcha(@RequestBody Map<String, String> request) {
        String email = request.get("email");
        if (email == null || email.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("message", "邮箱不能为空"));
        }
        try {
            restClient.get()
                .uri(uriBuilder -> uriBuilder
                    .path("/backend/user/email-captcha")
                    .queryParam("email", email)
                    .build())
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .toBodilessEntity();
            return ResponseEntity.ok().build();
        } catch (ResourceAccessException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("message", "TDC 后端服务不可达，请稍后重试"));
        } catch (HttpClientErrorException e) {
            return ResponseEntity.status(e.getStatusCode())
                .body(Map.of("message", "验证码发送失败: " + e.getStatusCode().value()));
        }
    }

    /**
     * 邮箱验证码登录。代理调用 center-data 的 /backend/login (type=email, POST)。
     *
     * <p>center-data 登录成功返回 {@code {data:{access_token:"xxx"}}}（ResultVo 格式），
     * 本方法提取 access_token 后返回简洁的 {@link LoginResult}。</p>
     *
     * @param request 包含 email 和 captcha 字段
     * @return 登录结果，成功 200 + accessToken，失败 401/500 + message
     */
    @PostMapping("/login")
    public ResponseEntity<Object> login(@RequestBody Map<String, String> request) {
        String email = request.get("email");
        String captcha = request.get("captcha");
        if (email == null || email.isBlank() || captcha == null || captcha.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("message", "邮箱和验证码不能为空"));
        }

        Map<String, String> body = Map.of(
            "type", "email",
            "email", email,
            "captcha", captcha);

        Map<String, Object> result;
        try {
            result = restClient.post()
                .uri("/backend/login")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(MAP_TYPE);
        } catch (ResourceAccessException e) {
            log.error("TDC backend unreachable during login", e);
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("message", "TDC 后端服务不可达，请稍后重试"));
        } catch (HttpClientErrorException e) {
            log.warn("Login failed with client error: status={}, body={}", e.getStatusCode(), e.getResponseBodyAsString());
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("message", "验证码错误或已过期"));
        } catch (HttpServerErrorException e) {
            log.error("TDC backend server error during login: status={}, body={}", e.getStatusCode(), e.getResponseBodyAsString());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("message", "TDC 后端服务异常，请稍后重试"));
        } catch (Exception e) {
            log.error("Unexpected error during login", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("message", "登录异常: " + e.getClass().getSimpleName() + " - " + e.getMessage()));
        }

        if (result == null) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("message", "登录响应为空"));
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) result.get("data");
        if (data == null) {
            Object msg = result.get("msg");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("message", msg != null ? msg.toString() : "登录失败"));
        }
        String accessToken = (String) data.get("access_token");
        if (accessToken == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("message", "登录失败: 未返回 token"));
        }
        return ResponseEntity.ok(new LoginResult(accessToken));
    }

    /**
     * 登录成功响应。
     *
     * @param accessToken 访问令牌
     */
    public record LoginResult(String accessToken) {}
}
