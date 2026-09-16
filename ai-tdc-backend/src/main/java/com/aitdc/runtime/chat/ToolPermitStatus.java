package com.aitdc.runtime.chat;

/**
 * 工具并发许可申请结果（三态）。
 *
 * <p>把"真的抢不到并发额度"与"调用线程被中断"严格区分开，避免上层把两者
 * 统一标记成 {@code rate_limited}，导致模型与自省报告把"请求被取消/线程遗留中断"
 * 误归因为"工具被限流"，进而沉淀出错误的经验规则。</p>
 *
 * @author ai-tdc
 * @date 2026-09-16
 */
public enum ToolPermitStatus {

    /** 已拿到许可，可以执行工具 */
    ACQUIRED,

    /** 在等待时间内始终未抢到并发许可，属于真限流 */
    RATE_LIMITED,

    /** 调用线程被中断（本轮请求被取消），与并发额度无关 */
    INTERRUPTED
}