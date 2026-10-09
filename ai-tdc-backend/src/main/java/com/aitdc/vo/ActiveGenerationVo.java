package com.aitdc.vo;

/**
 * 正在进行的对话生成条目 VO（前端历史抽屉「生成中」转圈展示用）。
 *
 * <p>数据来自后端内存注册表 activeGenerations（按当前登录用户过滤），
 * 刷新页面后前端据此恢复「生成中」标识；响应字段由 Jackson 全局 snake_case 序列化。
 *
 * @author ai-tdc
 * @date 2026-10-08
 */
public class ActiveGenerationVo {

    /** 会话ID */
    private String sessionId;

    /** 本轮生成开始时间戳（毫秒） */
    private long startedAt;

    public ActiveGenerationVo(String sessionId, long startedAt) {
        this.sessionId = sessionId;
        this.startedAt = startedAt;
    }

    public String getSessionId() {
        return sessionId;
    }

    public long getStartedAt() {
        return startedAt;
    }
}
