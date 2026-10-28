package com.aitdc.client;

import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.aitdc.context.AuthContextHolder;
import com.aitdc.dto.ToolApiResponse;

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

    /** Content-Disposition 中 filename*=UTF-8''xxx 形式（RFC 5987，优先解析） */
    private static final Pattern FILENAME_STAR_PATTERN =
            Pattern.compile("filename\\*=(?:UTF-8|utf-8)''([^;]+)");

    /** Content-Disposition 中 filename="xxx" 或 filename=xxx 形式 */
    private static final Pattern FILENAME_PLAIN_PATTERN =
            Pattern.compile("filename=\"?([^\";]+)\"?");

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
     * center-data 侧该路径无需登录鉴权，请求需携带项目、环境和安全校验头。
     */
    public String getInternal(String path) {
        return restClient.get()
            .uri(baseUrl + path)
            .header("project", "centerdata")
            .header("env", "pro")
            .header("secure-str", "54jdluQknShJqKSB")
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
     * 工具链统一交换入口：按 content-type 把响应区分为 JSON 文本与文件流。
     *
     * <p>背景（2026-10-20 事故）：export 类接口响应 xlsx 字节流，此前按 String 解码
     * 后塞进工具结果，\u0000 混入导致 chat_history（jsonb）落库失败、整轮回复丢失。
     * 本方法在字节层面分流：JSON/文本按 UTF-8 解码走原链路；
     * 文件流保留原始字节，由调用方上传 FastDFS 后回传下载 URL。</p>
     *
     * @param path        接口路径（含 /center-data 前缀或相对路径）
     * @param method      自研 HttpMethod 枚举
     * @param queryParams query 参数（GET/DELETE 用，可为 null）
     * @param body        请求体（POST/PUT 用，可为 null）
     * @return 文本或文件流响应载体
     */
    public ToolApiResponse exchangeForTool(com.aitdc.model.HttpMethod method,
                                           String path, Map<String, String> queryParams, Object body) {
        boolean withQuery = queryParams != null && !queryParams.isEmpty();
        String url = withQuery ? buildUrl(path, queryParams) : baseUrl + path;

        RestClient.RequestBodySpec spec = restClient.method(method.getSpringHttpMethod())
            .uri(URI.create(url))
            .headers(this::forwardAuthHeaders);
        // 请求体仅 POST/PUT/PATCH 携带，与原 get/post/put/delete 行为对齐
        if (body != null && method.getSpringHttpMethod() != org.springframework.http.HttpMethod.GET
                && method.getSpringHttpMethod() != org.springframework.http.HttpMethod.DELETE) {
            spec.body(body);
        }

        ResponseEntity<byte[]> entity = spec.retrieve().toEntity(byte[].class);
        byte[] raw = entity.getBody();
        MediaType contentType = entity.getHeaders().getContentType();

        if (isTextResponse(contentType)) {
            return ToolApiResponse.ofText(raw == null ? null : new String(raw, StandardCharsets.UTF_8));
        }
        return ToolApiResponse.ofFile(raw, contentType == null ? null : contentType.toString(),
            resolveFileName(entity.getHeaders(), contentType, path));
    }

    /**
     * 判断响应是否为可按文本处理的类型：JSON（含 +json 后缀）与 text/*。
     * 其余（octet-stream/excel/pdf/zip 等）一律按文件流处理。
     * content-type 缺失时按 JSON 文本兜底（与原 String 解码行为一致）。
     */
    private boolean isTextResponse(MediaType contentType) {
        if (contentType == null) {
            return true;
        }
        if (MediaType.APPLICATION_JSON.isCompatibleWith(contentType)) {
            return true;
        }
        String subtype = contentType.getSubtype();
        if (subtype != null && subtype.endsWith("+json")) {
            return true;
        }
        return "text".equalsIgnoreCase(contentType.getType());
    }

    /**
     * 解析下载文件名：Content-Disposition 的 filename*（RFC 5987）优先，
     * 其次 filename=；都缺失时用接口路径尾段 + 时间戳兜底。
     */
    private String resolveFileName(HttpHeaders headers, MediaType contentType, String path) {
        String disposition = headers.getFirst(HttpHeaders.CONTENT_DISPOSITION);
        if (disposition != null) {
            Matcher star = FILENAME_STAR_PATTERN.matcher(disposition);
            if (star.find()) {
                return URLDecoder.decode(star.group(1), StandardCharsets.UTF_8);
            }
            Matcher plain = FILENAME_PLAIN_PATTERN.matcher(disposition);
            if (plain.find()) {
                return plain.group(1);
            }
        }
        // 兜底：路径尾段 + 时间戳，扩展名由调用方按 content-type 单独推断
        String tail = path.substring(path.lastIndexOf('/') + 1);
        if (tail.isEmpty() || tail.contains("{")) {
            tail = "export";
        }
        return tail + "_" + System.currentTimeMillis();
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
        // 拉反射元数据改走 getInternal()（固定项目、环境和安全校验头，见 ApiMetadataService）
    }

    private void copyHeader(HttpServletRequest request, HttpHeaders headers, String name) {
        String value = request.getHeader(name);
        if (value != null) {
            headers.set(name, value);
        }
    }
}
