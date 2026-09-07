package com.aitdc.runtime.chat;

import java.util.List;

import org.springframework.stereotype.Component;

import com.aitdc.model.ChatHistory;

/**
 * 轻量上下文 token 估算器。
 *
 * <p>不引入 tiktoken 之类的重量级依赖，用字符级近似估算：
 * <ul>
 *   <li>中文/汉字：1 字 ≈ 1 token</li>
 *   <li>其它字符（英文/数字/符号）：约 4 字符 ≈ 1 token</li>
 * </ul>
 * 用于判断会话 token 用量是否触及模型上下文窗口预算，从而触发历史压缩。
 * 估算值允许误差（压缩本就是一种保守卸载策略），无需与底层分词器精确对齐。</p>
 *
 * @author ai-tdc
 * @date 2026-08-17
 */
@Component
public class ChatContextTokenEstimator {

    private static final double NON_HAN_TOKEN_RATIO = 0.25;

    /**
     * 估算一段文本的 token 数。
     */
    public int estimateText(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int han = 0;
        int other = 0;
        for (char c : text.toCharArray()) {
            if (Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN) {
                han++;
            } else {
                other++;
            }
        }
        return han + (int) Math.ceil(other * NON_HAN_TOKEN_RATIO);
    }

    /**
     * 估算一段会话历史（user/assistant 消息文本）占用的 token 数。
     */
    public int estimateHistory(List<ChatHistory> history) {
        if (history == null || history.isEmpty()) {
            return 0;
        }
        int total = 0;
        for (ChatHistory item : history) {
            if (item.getContent() == null || item.getContent().getText() == null) {
                continue;
            }
            total += estimateText(item.getContent().getText());
        }
        return total;
    }

    /**
     * 估算历史 + 额外上下文（当前提问 / 系统提示 / RAG 片段等）的总 token 数。
     */
    public int estimateTotal(List<ChatHistory> history, java.util.List<String> extraTexts) {
        int total = estimateHistory(history);
        if (extraTexts != null) {
            for (String extra : extraTexts) {
                total += estimateText(extra);
            }
        }
        return total;
    }
}