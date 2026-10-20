package com.aitdc.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 控制字符清洗工具测试集（2026-10-20 事故回归）：
 * xlsx 二进制流的 PK 头（\u0000\u0003 等）混入工具结果导致 PG jsonb 落库失败。
 *
 * @author ai-tdc
 * @date 2026-10-20
 */
class ControlCharSanitizerTest {

    @Test
    @DisplayName("NUL 与 zip 文件头控制字节（\\u0000\\u0003\\u0004）全部移除")
    void shouldRemoveNulAndZipHeaderBytes() {
        assertThat(ControlCharSanitizer.sanitize("PK\u0000\u0003\u0004rest")).isEqualTo("PKrest");
    }

    @Test
    @DisplayName("C0 控制字符（除 \\t\\n\\r）全部移除，zip 文件头字节清空")
    void shouldRemoveC0ExceptTabNewlineCr() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i <= 0x1F; i++) {
            sb.append((char) i);
        }
        String cleaned = ControlCharSanitizer.sanitize(sb.toString() + "end");
        // 仅剩 \t \n \r
        assertThat(cleaned).hasSize(3 + 3);
        assertThat(cleaned).endsWith("end");
        assertThat(cleaned).contains("\t", "\n", "\r");
    }

    @Test
    @DisplayName("DEL 与 C1 控制字符（\\u007F、\\u0080-\\u009F）移除")
    void shouldRemoveDelAndC1() {
        assertThat(ControlCharSanitizer.sanitize("a\u007Fb\u0085c\u009F")).isEqualTo("abc");
    }

    @Test
    @DisplayName("正常中文/英文/换行/制表符原样保留")
    void shouldKeepNormalText() {
        String text = "查询结果：105,312 条\n第二行\t制表符 end。";
        assertThat(ControlCharSanitizer.sanitize(text)).isEqualTo(text);
    }

    @Test
    @DisplayName("emoji 等合法非控制 Unicode 不受影响")
    void shouldKeepEmoji() {
        assertThat(ControlCharSanitizer.sanitize("结果 ✅ 🎵")).isEqualTo("结果 ✅ 🎵");
    }

    @Test
    @DisplayName("null 与空串原样返回，不抛异常")
    void shouldHandleNullAndEmpty() {
        assertThat(ControlCharSanitizer.sanitize(null)).isNull();
        assertThat(ControlCharSanitizer.sanitize("")).isEmpty();
    }
}
