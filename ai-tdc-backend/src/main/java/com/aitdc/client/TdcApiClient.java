package com.aitdc.client;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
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
 * <p>URL 拼接改为通过 CenterDataServiceLocator 从 Nacos 动态获取 center-data 实例地址,
 * 替代原来硬编码的 baseUrl。认证转发逻辑完全不变。
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Component
public class TdcApiClient {

    private final RestClient restClient;
    private final CenterDataServiceLocator serviceLocator;

    public TdcApiClient(RestClient tdcRestClient, CenterDataServiceLocator serviceLocator) {
        this.restClient = tdcRestClient;
        this.serviceLocator = serviceLocator;
    }

    /**
     * Execute a GET request to the TDC backend with auth header forwarding.
     *
     * @param path API path (relative to base URL, e.g. /backend/xxx)
     * @return response body as String (JSON)
     */
    public String get(String path) {
        return restClient.get()
            .uri(serviceLocator.getBaseUrl() + path)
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
        final String url = buildUrl(path, params);
        return restClient.get()
            .uri(URI.create(url))
            .headers(this::forwardAuthHeaders)
            .retrieve()
            .body(String.class);
    }

    /**
     * Execute a POST request with query parameters.
     * 用于后端 Controller 以 @RequestParam 接收参数（而非 @RequestBody）的 POST 接口，
     * 参数需以 query string 形式传递。
     *
     * @param path API path
     * @param params query parameters
     * @return response body as String (JSON)
     */
    public String postWithQueryParams(String path, Map<String, String> params) {
        final String url = buildUrl(path, params);
        return restClient.post()
            .uri(URI.create(url))
            .headers(this::forwardAuthHeaders)
            .retrieve()
            .body(String.class);
    }

    /**
     * 拼接 base-url + path + query string。手动拼 query,避免 RestClient uriBuilder 无 baseUrl 时的行为差异。
     */
    private String buildUrl(String path, Map<String, String> params) {
        String fullUrl = serviceLocator.getBaseUrl() + path;
        if (params != null && !params.isEmpty()) {
            StringBuilder qs = new StringBuilder();
            params.forEach((k, v) -> {
                if (qs.length() > 0) qs.append('&');
                qs.append(URLEncoder.encode(k, StandardCharsets.UTF_8))
                  .append('=')
                  .append(URLEncoder.encode(v, StandardCharsets.UTF_8));
            });
            fullUrl = fullUrl + "?" + qs;
        }
        return fullUrl;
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
            .uri(serviceLocator.getBaseUrl() + path)
            .headers(this::forwardAuthHeaders)
            .body(body)
            .retrieve()
            .body(String.class);
    }

    /**
     * Execute a PUT request to the TDC backend with auth header forwarding.
     *
     * @param path API path
     * @param body request body object
     * @return response body as String (JSON)
     */
    public String put(String path, Object body) {
        return restClient.put()
            .uri(serviceLocator.getBaseUrl() + path)
            .headers(this::forwardAuthHeaders)
            .body(body)
            .retrieve()
            .body(String.class);
    }

    /**
     * Execute a DELETE request to the TDC backend with auth header forwarding.
     *
     * @param path API path
     * @return response body as String (JSON)
     */
    public String delete(String path) {
        return restClient.delete()
            .uri(serviceLocator.getBaseUrl() + path)
            .headers(this::forwardAuthHeaders)
            .retrieve()
            .body(String.class);
    }

    /**
     * Execute a DELETE request with request body.
     *
     * @param path API path
     * @param body request body object
     * @return response body as String (JSON)
     */
    public String delete(String path, Object body) {
        return restClient.method(org.springframework.http.HttpMethod.DELETE)
            .uri(serviceLocator.getBaseUrl() + path)
            .headers(this::forwardAuthHeaders)
            .body(body)
            .retrieve()
            .body(String.class);
    }

    /**
     * Execute a DELETE request with query parameters.
     * 用于后端 Controller 以 @RequestParam 接收参数的 DELETE 接口（如白名单删除 tsid）。
     *
     * @param path API path
     * @param params query parameters
     * @return response body as String (JSON)
     */
    public String delete(String path, Map<String, String> params) {
        final String url = buildUrl(path, params);
        return restClient.delete()
            .uri(URI.create(url))
            .headers(this::forwardAuthHeaders)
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
