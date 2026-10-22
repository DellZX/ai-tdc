package com.aitdc.runtime.chat;

import java.util.List;

import org.springframework.security.core.Authentication;

import com.aitdc.model.ChatHistory;

/**
 * 一次聊天执行请求的运行时上下文。
 *
 * <p>所有"在主线程解析、需要在 Reactor 异步链路里使用"的信息都集中在这里，
 * 避免依赖 ThreadLocal（参考 AuthContextHolder 异步丢失的教训）。</p>
 *
 * @param sessionId       会话 id
 * @param turnId          单轮 id（UUID）
 * @param message         已组装好的用户消息文本（含 RAG context）
 * @param history         历史消息列表（压缩后保留的最近原文，已按预设过滤）
 * @param historySummary  历史摘要（长会话压缩时生成，为 null 表示未触发压缩）
 * @param userId          当前用户 id
 * @param userEmail       当前用户邮箱（工具调用认证用）
 * @param token           当前用户 bearer token（工具调用认证用）
 * @param authentication  Spring Security 认证对象（动态工具权限判定用）
 * @param preset          本次运行时预设
 * @param skill           用户 @技能 名（null 表示未指定）
 * @param pageRoute       悬浮球携带的前端当前路由（null 表示非悬浮球/未传）
 * @param fabActionKey    悬浮球功能点 key（human_bridge 会话建群时定位目标人配置；null 表示非功能点入口）
 */
public record ChatExecutionRequest(
        String sessionId,
        String turnId,
        String message,
        List<ChatHistory> history,
        String historySummary,
        Integer userId,
        String userEmail,
        String token,
        Authentication authentication,
        ChatRuntimePreset preset,
        String skill,
        String pageRoute,
        String fabActionKey) {

    /**
     * 兼容老调用方：不带 historySummary 的构造器。
     */
    public ChatExecutionRequest(String sessionId, String turnId, String message,
                                List<ChatHistory> history,
                                Integer userId, String userEmail, String token,
                                Authentication authentication, ChatRuntimePreset preset) {
        this(sessionId, turnId, message, history, null, userId, userEmail, token, authentication, preset, null, null, null);
    }

    /**
     * 兼容带 historySummary 的调用方（重放等），skill 为空。
     */
    public ChatExecutionRequest(String sessionId, String turnId, String message,
                                List<ChatHistory> history, String historySummary,
                                Integer userId, String userEmail, String token,
                                Authentication authentication, ChatRuntimePreset preset) {
        this(sessionId, turnId, message, history, historySummary, userId, userEmail, token, authentication, preset, null, null, null);
    }
}
