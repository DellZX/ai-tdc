package com.aitdc.vo;

/**
 * 上下文压缩结果响应（前端「上下文管理 Drawer」压缩按钮）。
 *
 * @param compacted   是否实际触发了压缩
 * @param summary     生成的摘要（未触发时为空）
 * @param originalSize 原始历史条数
 * @param compactedSize 被压缩的条数
 * @param remainingSize 保留的最近原文条数
 */
public record CompactionResultVo(
        boolean compacted,
        String summary,
        int originalSize,
        int compactedSize,
        int remainingSize
) {
}