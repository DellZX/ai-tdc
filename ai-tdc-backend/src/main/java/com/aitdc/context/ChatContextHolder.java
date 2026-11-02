package com.aitdc.context;

import reactor.core.publisher.Sinks;

/**
 * 请求级别的会话上下文持有者（sessionId / turnId）。
 *
 * <p>用途：文档生成等工具需要在执行时知道"当前是哪个会话哪一轮"，
 * 以便把生成的附件与会话/轮次关联（ai_td_chat_attachment 的 session_id/turn_id）。
 * 与 {@link AuthContextHolder} 同一套注入机制：
 * 由 ToolCallbackEventWrapper 在工具调用线程内写入，调用结束清理。</p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
public final class ChatContextHolder {

    private static final ThreadLocal<String> SESSION_ID = new ThreadLocal<>();
    private static final ThreadLocal<String> TURN_ID = new ThreadLocal<>();
    /** 悬浮球功能点 key：human_bridge 等会话工具据此定位功能点配置（如建群目标人） */
    private static final ThreadLocal<String> FAB_ACTION_KEY = new ThreadLocal<>();
    /** 本轮 SSE 发送通道：todo_write 等工具执行后向前端推自定义帧（todo:...） */
    private static final ThreadLocal<Sinks.Many<String>> SSE_SINK = new ThreadLocal<>();

    private ChatContextHolder() {}

    public static void setSessionId(String sessionId) { SESSION_ID.set(sessionId); }
    public static String getSessionId() { return SESSION_ID.get(); }

    public static void setTurnId(String turnId) { TURN_ID.set(turnId); }
    public static String getTurnId() { return TURN_ID.get(); }

    public static void setFabActionKey(String fabActionKey) { FAB_ACTION_KEY.set(fabActionKey); }
    public static String getFabActionKey() { return FAB_ACTION_KEY.get(); }

    public static void setSseSink(Sinks.Many<String> sink) { SSE_SINK.set(sink); }
    public static Sinks.Many<String> getSseSink() { return SSE_SINK.get(); }

    public static void clear() {
        SESSION_ID.remove();
        TURN_ID.remove();
        FAB_ACTION_KEY.remove();
        SSE_SINK.remove();
    }
}
