package com.aitdc.service.chat;

/**
 * 文本伪调用命中结果：记录命中的特征词与在累积文本中的起始位置。
 *
 * @param matchStart 命中位置（字符偏移，供日志与事件排查定位）
 * @param phrase     命中的特征词原文
 *
 * @author ai-tdc
 * @date 2026-10-17
 */
public record PseudoCallHit(int matchStart, String phrase) {
}
