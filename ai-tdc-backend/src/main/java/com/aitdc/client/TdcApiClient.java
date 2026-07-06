package com.aitdc.client;

import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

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
     * Supports both Bearer token and X-User-Email (SSO/gateway) authentication modes.
     */
    private void forwardAuthHeaders(HttpHeaders headers) {
        ServletRequestAttributes attributes =
            (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return;
        }
        HttpServletRequest request = attributes.getRequest();
        copyHeader(request, headers, "Authorization");
        copyHeader(request, headers, "X-User-Email");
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
