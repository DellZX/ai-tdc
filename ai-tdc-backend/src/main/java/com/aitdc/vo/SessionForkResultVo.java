package com.aitdc.vo;

/**
 * 会话 fork 响应。
 *
 * @param sourceSessionId 源会话 id
 * @param targetSessionId 目标会话 id（新会话）
 * @param forkedCount     实际复制的历史消息数
 */
public record SessionForkResultVo(
        String sourceSessionId,
        String targetSessionId,
        int forkedCount
) {
}
