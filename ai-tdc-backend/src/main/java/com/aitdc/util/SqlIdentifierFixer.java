package com.aitdc.util;

/**
 * ClickHouse 裸中文标识符修复工具。
 *
 * <p>背景：ClickHouse 23.3 词法层不支持非 ASCII 裸标识符（如 {@code AS 播放量}
 * 直接报 Code: 62 SYNTAX_ERROR, Unrecognized token），但反引号包裹的中文标识符
 * 完全合法（{@code AS `播放量`}）。AI 生成看板 SQL 时按工具描述要求使用中文别名，
 * 偶发漏写反引号导致执行失败——本工具对 SQL 做无感修复：裸中文标识符自动补反引号。</p>
 *
 * <p>扫描规则（状态机逐字符遍历）：
 * <ul>
 *   <li>单引号字符串字面量（含 '' 与 \ 转义）内部不处理——WHERE 里的中文值不能动；</li>
 *   <li>反引号包裹区域内部不处理——已经是合法标识符；</li>
 *   <li>行注释（--）与块注释（/* *&#47;）内部不处理；</li>
 *   <li>其余位置的标识符 token（字母/数字/下划线/CJK 连续段）含 CJK 字符时补反引号。</li>
 * </ul></p>
 *
 * @author ai-tdc
 * @date 2026-11-13
 */
public final class SqlIdentifierFixer {

    private SqlIdentifierFixer() {
    }

    /**
     * 裸中文标识符自动补反引号。
     *
     * @param sql 原始 SQL（允许 null/空串，原样返回）
     * @return 修复后的 SQL；无裸中文标识符时返回原串（引用相等/内容相等）
     */
    public static String quoteChineseIdentifiers(String sql) {
        if (sql == null || sql.isEmpty() || !containsChinese(sql)) {
            return sql;
        }
        StringBuilder out = new StringBuilder(sql.length() + 16);
        int i = 0;
        int n = sql.length();
        while (i < n) {
            char c = sql.charAt(i);
            // 单引号字符串字面量：原样透传，内部中文是数据不是标识符
            if (c == '\'') {
                int end = endOfStringLiteral(sql, i);
                out.append(sql, i, end);
                i = end;

            // 反引号标识符：内部已合法，整段透传
            } else if (c == '`') {
                int end = sql.indexOf('`', i + 1);
                end = end < 0 ? n : end + 1;
                out.append(sql, i, end);
                i = end;

            // 行注释：整行透传
            } else if (c == '-' && i + 1 < n && sql.charAt(i + 1) == '-') {
                int end = sql.indexOf('\n', i);
                end = end < 0 ? n : end;
                out.append(sql, i, end);
                i = end;

            // 块注释：整段透传
            } else if (c == '/' && i + 1 < n && sql.charAt(i + 1) == '*') {
                int end = sql.indexOf("*/", i + 2);
                end = end < 0 ? n : end + 2;
                out.append(sql, i, end);
                i = end;

            // 标识符 token：含 CJK 则补反引号，否则原样输出
            } else if (isIdentifierChar(c)) {
                int start = i;
                while (i < n && isIdentifierChar(sql.charAt(i))) {
                    i++;
                }
                String token = sql.substring(start, i);
                out.append(containsChinese(token) ? '`' + token + '`' : token);

            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /**
     * 是否含裸中文标识符（未包裹反引号的中文 token）——用于提案校验与执行层自愈触发判断。
     */
    public static boolean hasBareChineseIdentifier(String sql) {
        if (sql == null || sql.isEmpty() || !containsChinese(sql)) {
            return false;
        }
        return !quoteChineseIdentifiers(sql).equals(sql);
    }

    /** 文本是否含 CJK 汉字（基本区 + 扩展A + 兼容区） */
    public static boolean containsChinese(String text) {
        if (text == null) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            if (isCjk(text.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    /**
     * 单引号字符串字面量结束位置（含结束引号）。
     * ClickHouse 字符串转义：'' 连写与 \x 序列，二者都表示字面引号，不结束字符串。
     */
    private static int endOfStringLiteral(String sql, int start) {
        int i = start + 1;
        int n = sql.length();
        while (i < n) {
            char c = sql.charAt(i);
            if (c == '\\') {
                // 反斜杠转义序列：连同下一字符一起跳过
                i += 2;
                continue;
            }
            if (c == '\'') {
                // '' 连写为转义引号，仍在字符串内；否则字符串结束
                if (i + 1 < n && sql.charAt(i + 1) == '\'') {
                    i += 2;
                    continue;
                }
                return i + 1;
            }
            i++;
        }
        // 未闭合字符串：到底即止（后续交由 ClickHouse 报语法错误）
        return n;
    }

    /** 标识符字符：ASCII 字母/数字/下划线 或 CJK 汉字 */
    private static boolean isIdentifierChar(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
            || (c >= '0' && c <= '9') || c == '_' || isCjk(c);
    }

    /** CJK 汉字范围判断（\u3400-\u4dbf 扩展A / \u4e00-\u9fff 基本区 / \uf900-\ufaff 兼容区） */
    private static boolean isCjk(char c) {
        return (c >= '\u3400' && c <= '\u4dbf') || (c >= '\u4e00' && c <= '\u9fff')
            || (c >= '\uf900' && c <= '\ufaff');
    }
}
