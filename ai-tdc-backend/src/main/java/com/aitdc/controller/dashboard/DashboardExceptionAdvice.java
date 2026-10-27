package com.aitdc.controller.dashboard;

import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 看板域异常处理器（仅拦截 dashboard 包）：业务异常转 {code:400, message} JSON。
 *
 * <p>项目无全局 ControllerAdvice（既有接口业务异常走 Spring 默认 400 体，
 * 前端只能看到 HTTP 状态码拿不到原因）。看板的前端交互（过滤器/保存/分享）
 * 需要具体错误消息引导用户，且域级 aiRequest 解包逻辑会把
 * {@code code 非 0/200} 的 JSON 包装抛为 Error(message)——返回 200 + code=400
 * 正好被前端识别为业务失败并展示 message。</p>
 *
 * <p>限定 basePackageClasses 只覆盖看板 Controller，不改变其他接口既有行为。</p>
 *
 * @author ai-tdc
 * @date 2026-10-26
 */
@RestControllerAdvice(basePackageClasses = DashboardController.class)
public class DashboardExceptionAdvice {

    /** 业务参数/校验/权限类异常：消息面向用户可读（含表授权引导话术） */
    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    public ResponseEntity<Map<String, Object>> handleBusinessException(RuntimeException e) {
        return ResponseEntity.ok(Map.of("code", 400, "message", e.getMessage() == null ? "请求失败" : e.getMessage()));
    }
}
