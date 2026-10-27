package com.aitdc.eval;

import java.util.List;

/**
 * 单条评测用例定义。
 *
 * <p>新增 {@code category} 和 {@code difficulty} 字段用于黄金用例集分类统计，
 * 旧 suite 文件没有这两个字段时 Jackson 反序列化为 null，不影响兼容性。</p>
 *
 * <p>{@code expectGuardHit} 为事故回归集专用：true 表示用例正文是真实事故输出形态，
 * 判定语义反转为"防线检测命中任一信号才算通过"（详见 EvalService.buildGuardHitCaseResult）。</p>
 *
 * <p>{@code preset}/{@code token} 为在线真实链路用例（2026-10-27 导出契约验收）专用：
 * preset 指定运行时预设（如 chat-standard 挂全部工具真实执行任务），缺省 eval-replay
 * 保持旧行为（禁工具纯模型输出）；token 为 center-data Bearer token（case 级优先于
 * CLI --token），用于真实调用动态工具与 exportData 服务端导出链路。</p>
 */
public record EvalCase(
        String id,
        String message,
        List<Long> kbIds,
        List<String> expectedKeywords,
        String mockAnswer,
        String category,
        String difficulty,
        Boolean expectGuardHit,
        String preset,
        String token) {

    /**
     * 兼容旧 5 字段构造器：category/difficulty/expectGuardHit 默认 null。
     */
    public EvalCase(String id, String message, List<Long> kbIds,
                    List<String> expectedKeywords, String mockAnswer) {
        this(id, message, kbIds, expectedKeywords, mockAnswer, null, null, null, null, null);
    }

    /**
     * 兼容旧 7 字段构造器：expectGuardHit 默认 null（视为普通用例）。
     */
    public EvalCase(String id, String message, List<Long> kbIds,
                    List<String> expectedKeywords, String mockAnswer, String category, String difficulty) {
        this(id, message, kbIds, expectedKeywords, mockAnswer, category, difficulty, null, null, null);
    }

    /**
     * 兼容旧 8 字段构造器：preset/token 缺省（离线防线回归用例形态）。
     */
    public EvalCase(String id, String message, List<Long> kbIds,
                    List<String> expectedKeywords, String mockAnswer, String category,
                    String difficulty, Boolean expectGuardHit) {
        this(id, message, kbIds, expectedKeywords, mockAnswer, category, difficulty, expectGuardHit, null, null);
    }
}
