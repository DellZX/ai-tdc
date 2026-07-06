package com.aitdc.model;

/**
 * Maps integer DB IDs (backend_api.http_method_id) to Spring HttpMethod
 * instances.
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
public enum HttpMethod {

    GET(1, org.springframework.http.HttpMethod.GET),
    HEAD(2, org.springframework.http.HttpMethod.HEAD),
    POST(3, org.springframework.http.HttpMethod.POST),
    PUT(4, org.springframework.http.HttpMethod.PUT),
    PATCH(5, org.springframework.http.HttpMethod.PATCH),
    DELETE(6, org.springframework.http.HttpMethod.DELETE),
    OPTIONS(7, org.springframework.http.HttpMethod.OPTIONS);

    private final int id;
    private final org.springframework.http.HttpMethod springHttpMethod;

    HttpMethod(int id, org.springframework.http.HttpMethod springHttpMethod) {
        this.id = id;
        this.springHttpMethod = springHttpMethod;
    }

    public int getId() {
        return id;
    }

    public org.springframework.http.HttpMethod getSpringHttpMethod() {
        return springHttpMethod;
    }

    /**
     * Resolve an HttpMethod by its integer DB id.
     *
     * @param id integer id from backend_api.http_method_id
     * @return matching HttpMethod, or null if id is null or unmatched
     */
    public static HttpMethod fromId(Integer id) {
        if (id == null) {
            return null;
        }
        for (HttpMethod method : values()) {
            if (method.id == id) {
                return method;
            }
        }
        return null;
    }
}
