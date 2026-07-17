package com.aitdc.client;

import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.aitdc.context.AuthContextHolder;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Client for calling TDC backend APIs.
 * Forwards authentication headers (Authorization, X-User-Email, etc.)
 * from the incoming request to the TDC backend.
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Component
public class TdcApiClient {

    private final RestClient restClient;

    public TdcApiClient(RestClient tdcRestClient) {
        this.restClient = tdcRestClient;
    }

    /**
     * Execute a GET request to the TDC backend with auth header forwarding.
     *
     * @param path API path (relative to base URL)
     * @return response body as String (JSON)
     */
    public String get(String path) {
        return restClient.get()
            .uri(path)
            .headers(this::forwardAuthHeaders)
            .retrieve()
            .body(String.class);
    }

    /**
     * Execute a GET request with query parameters.
     *
     * @param path API path
     * @param params query parameters
     * @return response body as String (JSON)
     */
    public String get(String path, Map<String, String> params) {
        return restClient.get()
            .uri(uriBuilder -> {
                uriBuilder.path(path);
                if (params != null) {
                    params.forEach(uriBuilder::queryParam);
                }
                return uriBuilder.build();
            })
            .headers(this::forwardAuthHeaders)
            .retrieve()
            .body(String.class);
    }

    /**
     * Execute a POST request to the TDC backend with auth header forwarding.
     *
     * @param path API path
     * @param body request body object
     * @return response body as String (JSON)
     */
    public String post(String path, Object body) {
        return restClient.post()
            .uri(path)
            .headers(this::forwardAuthHeaders)
            .body(body)
            .retrieve()
            .body(String.class);
    }

    /**
     * Forward authentication headers from the current incoming request to the TDC backend.
     *
     * <p>TDC 后端支持两种认证方式：
     * <ol>
     *   <li>X-User-Email header（PreAuthenticated 模式，TDC 自动创建/查找用户）</li>
     *   <li>Bearer token（需与数据库 backend_user.credentials 匹配）</li>
     * </ol>
     * 优先使用 X-User-Email 方式，因为 TDC 的 Bearer token 是数据库验证而非 Redis。</p>
     *
     * <p>优先级：AuthContextHolder > RequestContextHolder。
     * AuthContextHolder 用于 Spring AI 工具调用等 RequestContextHolder 不可用的场景。</p>
     */
    private void forwardAuthHeaders(HttpHeaders headers) {
        // 优先使用 X-User-Email 方式（TDC PreAuthenticated 认证）
        String userEmail = AuthContextHolder.getUserEmail();
        if (userEmail != null) {
            headers.set("X-User-Email", userEmail);
            return;
        }

        // 回退到 Bearer token 方式
        String ctxToken = AuthContextHolder.getBearerToken();
        if (ctxToken != null) {
            headers.setBearerAuth(ctxToken);
            return;
        }

        // 回退到请求头转发
        ServletRequestAttributes attributes =
            (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return;
        }
        HttpServletRequest request = attributes.getRequest();
        copyHeader(request, headers, "X-User-Email");
        copyHeader(request, headers, "Authorization");
        copyHeader(request, headers, "X-User-Name");
        copyHeader(request, headers, "X-User-Avatar");
        copyHeader(request, headers, "X-User-Mobile");
    }

    private void copyHeader(HttpServletRequest request, HttpHeaders headers, String name) {
        String value = request.getHeader(name);
        if (value != null) {
            headers.set(name, value);
        }
    }
}
