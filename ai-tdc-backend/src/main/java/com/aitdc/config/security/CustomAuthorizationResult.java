package com.aitdc.config.security;

import org.springframework.security.authorization.AuthorizationResult;

/**
 * 自定义 {@link AuthorizationResult} 实现,仅封装 hasPermission 的判定结果。
 *
 * <p>Spring Security 7 起 {@code .access()} 仅接受 {@code AuthorizationManager},
 * 不再支持 SpEL 字符串(如 {@code "@securityConfig.hasPermission(request, authentication)"})。</p>
 *
 * <p>注意:使用普通 final 类而非 record,避免 JDK 25 编译的 record 字节码在运行时
 * 触发 {@link NoSuchMethodError}。</p>
 */
public final class CustomAuthorizationResult implements AuthorizationResult {
    private final boolean granted;

    public CustomAuthorizationResult(boolean granted) {
        this.granted = granted;
    }

    @Override
    public boolean isGranted() {
        return granted;
    }
}
