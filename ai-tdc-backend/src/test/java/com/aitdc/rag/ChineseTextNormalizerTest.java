package com.aitdc.rag;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * ChineseTextNormalizer 单测：繁→简转换、词汇级转换、幂等性、null/非中文安全。
 *
 * @author ai-tdc
 * @date 2026-10-21
 */
class ChineseTextNormalizerTest {

    private final ChineseTextNormalizer normalizer = new ChineseTextNormalizer();

    @Test
    @DisplayName("繁体单字转简体")
    void shouldConvertTraditionalChars() {
        assertEquals("天龙八部之宿敌", normalizer.toSimple("天龍八部之宿敵"));
        assertEquals("音乐", normalizer.toSimple("音樂"));
        assertEquals("版权信息", normalizer.toSimple("版權信息"));
    }

    @Test
    @DisplayName("繁体词汇级转换（OpenCC 默认词典为字符级 + 通用词汇）")
    void shouldConvertTraditionalVocabulary() {
        assertEquals("版权", normalizer.toSimple("版權"));
        assertEquals("资讯", normalizer.toSimple("資訊"));
        // 注意：默认 t2s 词典不含台湾特有词汇映射（"軟體→软件"属于 tw2sp 词典），
        // 只做字符级归一"軟體→软体"。字符归简后 embedding 语义对齐已足够。
        assertEquals("软体", normalizer.toSimple("軟體"));
    }

    @Test
    @DisplayName("简体输入幂等：转换一次与转换两次结果一致")
    void shouldBeIdempotentForSimpleText() {
        assertEquals("天龙八部之宿敌", normalizer.toSimple("天龙八部之宿敌"));
        String once = normalizer.toSimple("版權資訊管理與音樂發行");
        assertEquals(once, normalizer.toSimple(once));
    }

    @Test
    @DisplayName("null/空串/非中文原样返回")
    void shouldHandleNullOrNonChinese() {
        assertNull(normalizer.toSimple(null));
        assertEquals("", normalizer.toSimple(""));
        assertEquals("Music API v2", normalizer.toSimple("Music API v2"));
    }
}
