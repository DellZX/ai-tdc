package com.aitdc.vo;

/**
 * 会话上下文用量响应（前端「上下文管理 Drawer」展示）。
 *
 * @param usedTokens   已用 token（轻量估算值，允许误差）
 * @param maxTokens    当前模型的上下文窗口（token）
 * @param ratio        已用占用比（0~1）
 * @param messageCount 会话累计消息条数
 * @param turnCount    用户提问轮数（role=user 计数）
 */
public record ContextUsageVo(
        int usedTokens,
        int maxTokens,
        double ratio,
        int messageCount,
        int turnCount
) {
}