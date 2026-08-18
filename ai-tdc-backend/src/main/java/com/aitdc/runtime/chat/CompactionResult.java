package com.aitdc.runtime.chat;

import java.util.List;

import com.aitdc.model.ChatHistory;

/**
 * 长会话压缩结果。
 *
 * @param summary       历史摘要文本（为空表示本轮未触发压缩，直接用 originalHistory）
 * @param recentHistory 压缩后保留的最近原始消息列表（已剔除被压缩部分）
 * @param compacted     是否实际触发了压缩
 * @param originalSize  原始历史条数（用于日志/事件）
 * @param compactedSize 被压缩的条数
 */
public record CompactionResult(
        String summary,
        List<ChatHistory> recentHistory,
        boolean compacted,
        int originalSize,
        int compactedSize) {

    /** 未触发压缩的占位结果 */
    public static CompactionResult notCompacted(List<ChatHistory> history) {
        return new CompactionResult(null, history, false, history == null ? 0 : history.size(), 0);
    }
}
