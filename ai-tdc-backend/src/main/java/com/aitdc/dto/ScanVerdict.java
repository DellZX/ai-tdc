package com.aitdc.dto;

/**
 * 安全扫描结论：市场技能过结构检查 + 静态扫描后的处置结果。
 *
 * @param approved 是否通过（true=可发布，false=拒绝）
 * @param reason   结论原因（拒绝时写明命中规则，摘要与飞书通知用）
 *
 * @author ai-tdc
 * @date 2026-09-23
 */
public record ScanVerdict(boolean approved, String reason) {

    /** 通过结论 */
    public static ScanVerdict approve() {
        return new ScanVerdict(true, "结构检查与静态扫描均通过");
    }

    /** 拒绝结论 */
    public static ScanVerdict reject(String reason) {
        return new ScanVerdict(false, reason);
    }
}
