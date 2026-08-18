package com.aitdc.dto;

import java.util.Map;

import org.springframework.http.HttpStatus;

/**
 * 认证动作返回结果。
 *
 * <p>承载 AuthApplicationService 各登录/发短信/校验方法的统一返回结构,包含 HTTP 状态码与响应体。</p>
 */
public record AuthActionResult(HttpStatus status, Map<String, Object> body) {
}
