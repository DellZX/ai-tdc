package com.aitdc.runtime.chat;

/**
 * 一次工具并发许可申请的结果凭证。
 *
 * <p>Redisson 的 {@code RPermitExpirableSemaphore} 要求 "谁申请、用原 ID 释放"，
 * 因此申请成功后必须把两层的许可 ID（全局 + 单工具）原样带回，供工具执行结束后释放。
 * 未申请成功时两个 ID 均为 null。</p>
 *
 * @param status          申请结果三态
 * @param globalPermitId  全局并发许可 ID，未申请/不限制该维度时为 null
 * @param perToolPermitId 单工具并发许可 ID，未申请/不限制该维度时为 null
 *
 * @author ai-tdc
 * @date 2026-09-16
 */
public record ToolPermit(ToolPermitStatus status, String globalPermitId, String perToolPermitId) {

    /** 申请成功 */
    public static ToolPermit acquired(String globalPermitId, String perToolPermitId) {
        return new ToolPermit(ToolPermitStatus.ACQUIRED, globalPermitId, perToolPermitId);
    }

    /** 等待超时仍未抢到许可（真限流） */
    public static ToolPermit rateLimited() {
        return new ToolPermit(ToolPermitStatus.RATE_LIMITED, null, null);
    }

    /** 调用线程被中断 */
    public static ToolPermit interrupted() {
        return new ToolPermit(ToolPermitStatus.INTERRUPTED, null, null);
    }

    public boolean isAcquired() {
        return status == ToolPermitStatus.ACQUIRED;
    }
}