package com.aitdc.runtime.chat;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.aitdc.config.ToolExecutionProperties;

/**
 * 工具调用并发治理器（按 tool_name 维度限流 + 全局兜底）。
 *
 * <p>解决场景：模型在一次推理中并发触发多个相同工具（如同时查 3 个榜单），
 * 或单 turn 内工具调用总数过多，把下游接口打爆。
 *
 * <p>两层限流：
 * <ol>
 *   <li>per-tool：同一个工具名同时最多 {@code maxConcurrentPerTool} 个调用在执行</li>
 *   <li>global：跨所有工具名的总并发上限 {@code maxConcurrentTotal}，作为兜底</li>
 * </ol>
 *
 * <p>必须是单例 Bean：ToolCallbackEventWrapper 是每次请求 new 出来的，
 * 限流状态只有放在共享组件里才能跨请求生效。</p>
 *
 * @author ai-tdc
 * @date 2026-08-31
 */
@Component
public class ToolConcurrencyLimiter {

    private static final Logger log = LoggerFactory.getLogger(ToolConcurrencyLimiter.class);

    private final ToolExecutionProperties properties;

    /** 工具名 -> 该工具的信号量（懒创建） */
    private final Map<String, Semaphore> perToolSemaphores = new ConcurrentHashMap<>();

    /** 全局兜底信号量 */
    private final Semaphore globalSemaphore;

    public ToolConcurrencyLimiter(ToolExecutionProperties properties) {
        this.properties = properties;
        int total = properties.getMaxConcurrentTotal();
        // 0 表示不限制，用最大许可数代替
        this.globalSemaphore = new Semaphore(total > 0 ? total : Integer.MAX_VALUE);
    }

    /**
     * 尝试在指定超时内拿到并发许可。
     *
     * @param toolName  工具名
     * @param timeoutMs 最长等待毫秒数
     * @return true 拿到许可；false 超时未拿到（调用方应返回 rate_limited 错误）
     */
    public boolean tryAcquire(String toolName, long timeoutMs) {
        // 阶段一：拿全局许可（拿失败时未持有任何许可，直接返回即可）
        try {
            if (!globalSemaphore.tryAcquire(timeoutMs, TimeUnit.MILLISECONDS)) {
                log.warn("Tool rate limited (global): tool={}, limit={}",
                    toolName, properties.getMaxConcurrentTotal());
                return false;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }

        // 阶段二：拿单工具许可（失败时必须释放已拿到的全局许可，否则泄漏）
        Semaphore perTool = getOrCreatePerToolSemaphore(toolName);
        if (perTool == null) {
            return true;
        }
        try {
            if (perTool.tryAcquire(timeoutMs, TimeUnit.MILLISECONDS)) {
                return true;
            }
            globalSemaphore.release();
            log.warn("Tool rate limited (per-tool): tool={}, limit={}",
                toolName, properties.getMaxConcurrentPerTool());
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            globalSemaphore.release();
            return false;
        }
    }

    /**
     * 释放并发许可。
     *
     * <p>按 per-tool / global 两层对称释放。找信号量的逻辑与 tryAcquire 一致，
     * 但用 get 而不是 computeIfAbsent，避免 release 路径凭空创建信号量。</p>
     */
    public void release(String toolName) {
        Semaphore perTool = perToolSemaphores.get(toolName);
        if (perTool != null) {
            perTool.release();
        }
        globalSemaphore.release();
    }

    private Semaphore getOrCreatePerToolSemaphore(String toolName) {
        int limit = properties.getMaxConcurrentPerTool();
        if (limit <= 0) {
            // 0 表示不限制单工具并发
            return null;
        }
        return perToolSemaphores.computeIfAbsent(toolName, name -> new Semaphore(limit));
    }
}
