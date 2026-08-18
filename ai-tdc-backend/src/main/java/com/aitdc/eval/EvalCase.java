package com.aitdc.eval;

import java.util.List;

/**
 * 单条评测用例定义。
 *
 * <p>新增 {@code category} 和 {@code difficulty} 字段用于黄金用例集分类统计，
 * 旧 suite 文件没有这两个字段时 Jackson 反序列化为 null，不影响兼容性。</p>
 */
public record EvalCase(
        String id,
        String message,
        List<Long> kbIds,
        List<String> expectedKeywords,
        String mockAnswer,
        String category,
        String difficulty) {

    /**
     * 兼容旧 5 字段构造器：category/difficulty 默认 null。
     */
    public EvalCase(String id, String message, List<Long> kbIds,
                    List<String> expectedKeywords, String mockAnswer) {
        this(id, message, kbIds, expectedKeywords, mockAnswer, null, null);
    }
}
