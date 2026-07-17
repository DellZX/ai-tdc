package com.aitdc.context;

/**
 * 请求级别的认证上下文持有者。
 *
 * <p>用于在 Spring AI 工具调用等无法直接访问
 * {@code RequestContextHolder} 的场景下传递认证信息。
 * 基于 {@link ThreadLocal}，在请求入口设置，请求结束时清理。</p>
 *
 * @author ai-tdc
 * @date 2026-07-15
 */
public final class AuthContextHolder {

    private static final ThreadLocal<String> BEARER_TOKEN = new ThreadLocal<>();
    private static final ThreadLocal<String> USER_EMAIL = new ThreadLocal<>();

    private AuthContextHolder() {}

    /**
     * 设置当前请求的 Bearer token。
     *
     * @param token Bearer token（不含 "Bearer " 前缀）
     */
    public static void setBearerToken(String token) {
        BEARER_TOKEN.set(token);
    }

    /**
     * 获取当前请求的 Bearer token。
     *
     * @return token 字符串，没有则返回 null
     */
    public static String getBearerToken() {
        return BEARER_TOKEN.get();
    }

    /**
     * 设置当前请求的用户邮箱（用于 TDC X-User-Email 认证）。
     *
     * @param email 用户邮箱
     */
    public static void setUserEmail(String email) {
        USER_EMAIL.set(email);
    }

    /**
     * 获取当前请求的用户邮箱。
     *
     * @return 邮箱字符串，没有则返回 null
     */
    public static String getUserEmail() {
        return USER_EMAIL.get();
    }

    /**
     * 清除当前线程的认证上下文。
     */
    public static void clear() {
        BEARER_TOKEN.remove();
        USER_EMAIL.remove();
    }
}
