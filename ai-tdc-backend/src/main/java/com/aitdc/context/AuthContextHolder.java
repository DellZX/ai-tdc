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
    private static final ThreadLocal<Integer> USER_ID = new ThreadLocal<>();

    private AuthContextHolder() {}

    public static void setBearerToken(String token) { BEARER_TOKEN.set(token); }
    public static String getBearerToken() { return BEARER_TOKEN.get(); }

    public static void setUserEmail(String email) { USER_EMAIL.set(email); }
    public static String getUserEmail() { return USER_EMAIL.get(); }

    public static void setUserId(Integer id) { USER_ID.set(id); }
    public static Integer getUserId() { return USER_ID.get(); }

    public static void clear() {
        BEARER_TOKEN.remove();
        USER_EMAIL.remove();
        USER_ID.remove();
    }
}
