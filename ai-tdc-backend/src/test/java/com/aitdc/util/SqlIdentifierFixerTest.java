package com.aitdc.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link SqlIdentifierFixer} 裸中文标识符修复单元测试。
 *
 * <p>覆盖：裸中文别名补反引号、字符串字面量内中文不动、已包裹标识符不动、
 * 注释内不动、无中文原样返回、containsChinese 判断。</p>
 *
 * @author ai-tdc
 * @date 2026-11-13
 */
class SqlIdentifierFixerTest {

    @Test
    @DisplayName("AS 后裸中文别名自动补反引号")
    void shouldQuoteBareChineseAlias() {
        String fixed = SqlIdentifierFixer.quoteChineseIdentifiers(
            "SELECT sum(play_count) AS 播放量 FROM view_data.t");
        assertThat(fixed).isEqualTo("SELECT sum(play_count) AS `播放量` FROM view_data.t");
    }

    @Test
    @DisplayName("裸中文列名（SELECT/WHERE/GROUP BY 位置）均补反引号")
    void shouldQuoteBareChineseColumn() {
        assertThat(SqlIdentifierFixer.quoteChineseIdentifiers("SELECT 日期,播放量 FROM t WHERE 日期 >= '2026-01-01'"))
            .isEqualTo("SELECT `日期`,`播放量` FROM t WHERE `日期` >= '2026-01-01'");
    }

    @Test
    @DisplayName("单引号字符串字面量内的中文不处理（业务过滤值）")
    void shouldKeepChineseInsideStringLiteral() {
        assertThat(SqlIdentifierFixer.quoteChineseIdentifiers("SELECT * FROM t WHERE name = '周杰伦''的歌'"))
            .isEqualTo("SELECT * FROM t WHERE name = '周杰伦''的歌'");
    }

    @Test
    @DisplayName("已反引号包裹的中文标识符不重复包裹")
    void shouldKeepQuotedIdentifier() {
        assertThat(SqlIdentifierFixer.quoteChineseIdentifiers("SELECT sum(a) AS `播放量` FROM t"))
            .isEqualTo("SELECT sum(a) AS `播放量` FROM t");
    }

    @Test
    @DisplayName("注释内的中文不处理")
    void shouldKeepChineseInsideComment() {
        assertThat(SqlIdentifierFixer.quoteChineseIdentifiers(
            "SELECT 1 -- 播放量注释\n/* 播放量块注释 */ FROM t WHERE a = 播放量"))
            .isEqualTo("SELECT 1 -- 播放量注释\n/* 播放量块注释 */ FROM t WHERE a = `播放量`");
    }

    @Test
    @DisplayName("无中文 SQL 原样返回")
    void shouldReturnSameWithoutChinese() {
        String sql = "SELECT sum(play_count) AS play_cnt FROM t GROUP BY dt";
        assertThat(SqlIdentifierFixer.quoteChineseIdentifiers(sql)).isEqualTo(sql);
    }

    @Test
    @DisplayName("null/空串原样返回")
    void shouldHandleNullAndEmpty() {
        assertThat(SqlIdentifierFixer.quoteChineseIdentifiers(null)).isNull();
        assertThat(SqlIdentifierFixer.quoteChineseIdentifiers("")).isEmpty();
    }

    @Test
    @DisplayName("containsChinese/hasBareChineseIdentifier 判断准确")
    void shouldDetectChineseCorrectly() {
        assertThat(SqlIdentifierFixer.containsChinese("AS 播放量")).isTrue();
        assertThat(SqlIdentifierFixer.containsChinese("AS play_cnt")).isFalse();
        assertThat(SqlIdentifierFixer.containsChinese(null)).isFalse();
        // 已包裹不算裸中文
        assertThat(SqlIdentifierFixer.hasBareChineseIdentifier("AS `播放量`")).isFalse();
        // 裸写才算
        assertThat(SqlIdentifierFixer.hasBareChineseIdentifier("AS 播放量")).isTrue();
    }
}
