package com.aitdc.mcp.tool;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import com.aitdc.context.AuthContextHolder;
import com.aitdc.service.userprofile.UserProfileService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * UserProfileMemoryTools 键名防御测试。
 *
 * <p>背景（会话 0a64a13d / 13363 等多次事故）：模型偶发用 fact_key / key 等
 * snake_case 变体键名调用，Spring AI 按 Java 参数名绑定后值为 null，
 * 直接落库撞 fact_key 非空约束。修复后：描述文案与 camelCase 键名对齐，
 * 且绑定为空时立即返回纠正提示，不再触达 DB。</p>
 *
 * @author ai-tdc
 * @date 2026-10-12
 */
class UserProfileMemoryToolsTest {

    private static final Integer USER_ID = 42;

    private UserProfileService userProfileService;
    private UserProfileMemoryTools tools;

    @BeforeEach
    void setUp() {
        AuthContextHolder.setUserId(USER_ID);
        userProfileService = Mockito.mock(UserProfileService.class);
        tools = new UserProfileMemoryTools(userProfileService);
    }

    @AfterEach
    void tearDown() {
        AuthContextHolder.clear();
    }

    @Test
    @DisplayName("键名变体导致绑定失败（factKey=null）时返回纠正提示，不触达 DB")
    void shouldReturnCorrectiveMessageWhenKeyBindingFails() {
        String result = tools.rememberUserFact(null, "主要看抖音数据", "stable");

        assertThat(result).contains("factKey");
        verify(userProfileService, never()).rememberFact(
            Mockito.any(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("value 为空同样拦截（如模型只传了 factKey）")
    void shouldBlockWhenValueMissing() {
        String result = tools.rememberUserFact("常用平台", null, null);

        assertThat(result).contains("factValue");
        verify(userProfileService, never()).rememberFact(
            Mockito.any(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("正常 camelCase 入参：trim 后透传 service，factType 缺省为 stable")
    void shouldPassThroughWhenBoundCorrectly() {
        Mockito.when(userProfileService.rememberFact(
                eq(USER_ID), eq("常用平台"), eq("主要看抖音的数据"), eq("stable"), eq("user_tool")))
            .thenReturn("已记住：常用平台 → 主要看抖音的数据");

        String result = tools.rememberUserFact(" 常用平台 ", " 主要看抖音的数据 ", null);

        assertThat(result).contains("已记住");
    }

    @Test
    @DisplayName("forgetUserFact 绑定失败时同样拦截")
    void shouldBlockForgetWhenKeyMissing() {
        String result = tools.forgetUserFact(null);

        assertThat(result).contains("factKey");
        verify(userProfileService, never()).forgetFact(Mockito.any(), anyString());
    }
}
