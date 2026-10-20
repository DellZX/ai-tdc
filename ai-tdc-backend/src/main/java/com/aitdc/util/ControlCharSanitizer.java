package com.aitdc.util;

import java.util.regex.Pattern;

/**
 * 控制字符清洗工具：移除文本中的 NUL 与不可见控制字符。
 *
 * <p>背景（2026-10-20 事故）：工具返回的文件二进制流（xlsx 的 PK 头含 \u0000）
 * 混进工具调用记录后，PostgreSQL 的 jsonb/text 列拒绝 NUL 字符，
 * 导致 chat_history 落库失败、整轮 AI 回复丢失。
 * 本清洗用于两条防线：
 * <ul>
 *   <li>工具执行出口（ToolCallbackEventWrapper）：回传模型前清洗</li>
 *   <li>历史落库前（ChatHistoryService）：写入 chat_history 事件表前兜底</li>
 * </ul>
 * 保留 \t \n \r 三个合法控制字符，移除其余 C0/C1 控制字符与 DEL。</p>
 *
 * @author ai-tdc
 * @date 2026-10-20
 */
public final class ControlCharSanitizer {

    /**
     * 匹配需移除的字符：C0 控制字符（除 \t \n \r）、DEL（\u007F）、C1 控制字符（\u0080-\u009F）。
     */
    private static final Pattern ILLEGAL_CONTROL_CHARS =
            Pattern.compile("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F\\u0080-\\u009F]");

    private ControlCharSanitizer() {
    }

    /**
     * 清洗文本中的非法控制字符。
     *
     * @param text 原始文本（可为 null）
     * @return 清洗后的文本；null 输入原样返回 null
     */
    public static String sanitize(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        return ILLEGAL_CONTROL_CHARS.matcher(text).replaceAll("");
    }
}
