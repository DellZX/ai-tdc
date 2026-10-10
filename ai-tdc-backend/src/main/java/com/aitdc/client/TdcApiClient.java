package com.aitdc.client;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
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
 * <p>center-data 调用走固定域名直连(base-url 来自配置项 tdc.api.base-url),
 * 已脱离 Nacos 服务发现。认证转发逻辑完全不变。
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Component
public class TdcApiClient {

    private final RestClient restClient;

    /** center-data 固定访问地址(含 context-path,如 https://tdc.taihe.com/center-data) */
    private final String baseUrl;

    public TdcApiClient(RestClient tdcRestClient,
                        @Value("${tdc.api.base-url}") String baseUrl) {
        this.restClient = tdcRestClient;
        this.baseUrl = baseUrl;
    }

    /**
     * 内部直连 GET：后台线程/定时任务等无用户上下文场景专用。
     * center-data 侧该路径已加白名单，防伪靠 X-Internal-Token 请求头（固定值 ai-tdc）。
     */
    public String getInternal(String path) {
        return restClient.get()
            .uri(baseUrl + path)
            .header("X-Internal-Token", "ai-tdc")
            .retrieve()
            .body(String.class);
    }

    /**
     * Execute a GET request to the TDC backend with auth header forwarding.
     *
     * @param path API path (relative to base URL, e.g. /backend/xxx)
     * @return response body as String (JSON)
     */
    public String get(String path) {
        return restClient.get()
            .uri(baseUrl + path)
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
        String fullUrl = baseUrl + path;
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
            .uri(baseUrl + path)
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
            .uri(baseUrl + path)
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
            .uri(baseUrl + path)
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
            .uri(baseUrl + path)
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
     *   <li>Bearer token（需与数据库 backend_user.credentials 匹配）</li>
     *   <li>X-User-Email header（PreAuthenticated 模式，TDC 自动创建/查找用户）</li>
     * </ol>
     * 优先使用 Bearer token：实测 center-data 的 X-User-Email(PreAuthenticated) 流程
     * 存在间歇性 500，Bearer 认证链路稳定（连续多次调用全部成功）。</p>
     *
     * <p>优先级：AuthContextHolder > RequestContextHolder。
     * AuthContextHolder 用于 Spring AI 工具调用等 RequestContextHolder 不可用的场景。</p>
     */
    private void forwardAuthHeaders(HttpHeaders headers) {
        // 优先使用 Bearer token 方式（center-data 实测该链路最稳定）
        String ctxToken = AuthContextHolder.getBearerToken();
        if (ctxToken != null) {
            headers.setBearerAuth(ctxToken);
            return;
        }

        // 回退到 X-User-Email 方式（PreAuthenticated 认证）
        String userEmail = AuthContextHolder.getUserEmail();
        if (userEmail != null) {
            headers.set("X-User-Email", userEmail);
            return;
        }

        // 回退到请求头转发
        ServletRequestAttributes attributes =
            (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
            HttpServletRequest request = attributes.getRequest();
            copyHeader(request, headers, "X-User-Email");
            copyHeader(request, headers, "Authorization");
            copyHeader(request, headers, "X-User-Name");
            copyHeader(request, headers, "X-User-Avatar");
            copyHeader(request, headers, "X-User-Mobile");
            if (headers.get(HttpHeaders.AUTHORIZATION) != null) {
                return;
            }
        }

        // 后台线程场景（无任何用户上下文）不再回退写死 token：
        // 拉反射元数据改走 getInternal()（X-Internal-Token 白名单头，见 ApiMetadataService）
    }

    private void copyHeader(HttpServletRequest request, HttpHeaders headers, String name) {
        String value = request.getHeader(name);
        if (value != null) {
            headers.set(name, value);
        }
    }
}
