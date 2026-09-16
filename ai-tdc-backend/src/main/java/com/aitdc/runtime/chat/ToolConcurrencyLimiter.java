package com.aitdc.runtime.chat;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import org.redisson.api.RPermitExpirableSemaphore;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.aitdc.config.ToolExecutionProperties;

/**
 * 工具调用并发治理器（跨实例分布式限流，按 tool_name 维度 + 全局兜底）。
 *
 * <p>解决场景：模型在一次推理中并发触发多个工具，或多用户同时在用，
 * 把下游 center-data 接口打爆。限流状态必须跨实例共享，
 * 否则 N 台实例各自限流等于把总额度放大 N 倍。</p>
 *
 * <p>两层限流（均由 Redis 中的可过期信号量承载，全集群共享同一份额度）：
 * <ol>
 *   <li>per-tool：同名工具同时在执行的调用数上限 {@code maxConcurrentPerTool}</li>
 *   <li>global：所有工具同时在执行的总数上限 {@code maxConcurrentTotal}，作为兜底</li>
 * </ol>
 *
 * <p>为什么用 {@link RPermitExpirableSemaphore} 而不是本地 {@code Semaphore}：
 * 每个许可在申请时带一个租期，执行结束显式释放；若实例崩溃/释放漏掉，
 * 许可到期由 Redis 自动回收，不会像本地信号量那样永久泄漏额度。</p>
 *
 * <p>返回三态（见 {@link ToolPermitStatus}）：抢到 / 真限流 / 线程被中断，
 * 由调用方分别处理，避免错误归因失真。</p>
 *
 * <p>降级策略：Redis 不可用时 fail-open（放行 + 告警），宁可短时限流失效也不能阻断对话。</p>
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

    /** 全局并发信号量 key（与业务数据同前缀域） */
    private static final String GLOBAL_SEMAPHORE_KEY = "ai_tdc:tool:semaphore:global";

    /** 单工具并发信号量 key 前缀，实际 key 为前缀 + 工具名 */
    private static final String PER_TOOL_SEMAPHORE_KEY_PREFIX = "ai_tdc:tool:semaphore:";

    /** 许可租期缺省值（毫秒）：配置缺失/非法时的兜底，保证许可最终能被自动回收 */
    private static final long DEFAULT_PERMIT_LEASE_MS = 60_000L;

    private final ToolExecutionProperties properties;

    private final RedissonClient redissonClient;

    /**
     * 已完成许可数初始化的信号量 key。
     * 只需在每个实例启动后初始化一次，避免每次工具调用都多发一条 trySetPermits 指令；
     * 初始化失败时会移除，下一次调用重试。
     */
    private final Set<String> initializedKeys = ConcurrentHashMap.newKeySet();

    public ToolConcurrencyLimiter(ToolExecutionProperties properties, RedissonClient redissonClient) {
        this.properties = properties;
        this.redissonClient = redissonClient;
    }

    /**
     * 尝试在指定超时内拿到两层并发许可。
     *
     * @param toolName  工具名
     * @param timeoutMs 最长等待毫秒数
     * @return 三态结果凭证；{@code ACQUIRED} 时携带许可 ID，其余状态 ID 为 null
     */
    public ToolPermit tryAcquire(String toolName, long timeoutMs) {
        // 全局许可（未持有任何许可前失败，直接返回即可，不涉及归还）
        RPermitExpirableSemaphore global = null;
        RPermitExpirableSemaphore perTool = null;
        String globalPermitId = null;
        // 是否把许可"交出去"给了调用方：未交出的都要在 finally 里归还，避免占用额度
        boolean kept = false;

        try {
            global = globalSemaphore();
            if (global != null) {
                globalPermitId = global.tryAcquire(timeoutMs, permitLeaseMs(), TimeUnit.MILLISECONDS);
                if (globalPermitId == null) {
                    log.warn("Tool rate limited (global): tool={}, limit={}",
                        toolName, properties.getMaxConcurrentTotal());
                    return ToolPermit.rateLimited();
                }
            }

            // 单工具许可：拿不到时必须归还已到手的全局许可
            perTool = perToolSemaphore(toolName);
            String perToolPermitId = null;
            if (perTool != null) {
                perToolPermitId = perTool.tryAcquire(timeoutMs, permitLeaseMs(), TimeUnit.MILLISECONDS);
                if (perToolPermitId == null) {
                    log.warn("Tool rate limited (per-tool): tool={}, limit={}",
                        toolName, properties.getMaxConcurrentPerTool());
                    return ToolPermit.rateLimited();
                }
            }

            kept = true;
            return ToolPermit.acquired(globalPermitId, perToolPermitId);
        } catch (InterruptedException e) {
            // 线程被中断：如实上报中断，且不重设中断位（重设会污染复用的池化线程，形成自激失败）
            log.warn("Tool permit acquire interrupted: tool={}", toolName);
            return ToolPermit.interrupted();
        } catch (Exception e) {
            // Redis 不可用等异常：fail-open 放行并告警，宁可限流短时失效也不能阻断对话
            log.error("工具并发限流 Redis 异常，降级放行(fail-open): tool={}", toolName, e);
            return ToolPermit.acquired(null, null);
        } finally {
            // 非成功出口统一归还全局许可（中断/单工具限流/异常路径）
            if (!kept && globalPermitId != null) {
                releaseQuietly(global, globalPermitId);
            }
        }
    }

    /**
     * 释放并发许可。
     *
     * <p>未申请的许可（限流/中断/fail-open 放行）无需释放，直接跳过；
     * 释放失败只告警，租期到期后由 Redis 自动回收，不会永久占用额度。</p>
     */
    public void release(String toolName, ToolPermit permit) {
        if (permit == null || !permit.isAcquired()) {
            return;
        }
        if (permit.perToolPermitId() != null) {
            releaseQuietly(redissonClient.getPermitExpirableSemaphore(PER_TOOL_SEMAPHORE_KEY_PREFIX + toolName),
                permit.perToolPermitId());
        }
        if (permit.globalPermitId() != null) {
            releaseQuietly(redissonClient.getPermitExpirableSemaphore(GLOBAL_SEMAPHORE_KEY),
                permit.globalPermitId());
        }
    }

    /** 全局信号量；总并发配成 0 表示不限制，返回 null */
    private RPermitExpirableSemaphore globalSemaphore() {
        return obtainSemaphore(GLOBAL_SEMAPHORE_KEY, properties.getMaxConcurrentTotal());
    }

    /** 单工具信号量；单工具并发配成 0 表示不限制，返回 null */
    private RPermitExpirableSemaphore perToolSemaphore(String toolName) {
        return obtainSemaphore(PER_TOOL_SEMAPHORE_KEY_PREFIX + toolName, properties.getMaxConcurrentPerTool());
    }

    /**
     * 取信号量对象，并保证该 key 的许可数已初始化。
     *
     * <p>每个 key 在每个实例生命周期内只初始化一次：Redis 中该 key 已存在许可数时
     * {@code trySetPermits} 返回 false（属正常情况，说明别的实例已初始化）。
     * 所以调整并发上限后需要删除对应 key（或等全部实例重启）才会生效。</p>
     */
    private RPermitExpirableSemaphore obtainSemaphore(String key, int limit) {
        if (limit <= 0) {
            return null;
        }
        RPermitExpirableSemaphore semaphore = redissonClient.getPermitExpirableSemaphore(key);
        if (initializedKeys.add(key)) {
            try {
                boolean initialized = semaphore.trySetPermits(limit);
                log.info("Tool concurrency semaphore ready: key={}, permits={}, newlyInitialized={}",
                    key, limit, initialized);
            } catch (RuntimeException e) {
                // 初始化失败不能把 key 标记为已初始化，否则后续 acquire 会永久拿不到许可
                initializedKeys.remove(key);
                throw e;
            }
        }
        return semaphore;
    }

    /** 尽力归还许可，失败只告警 */
    private void releaseQuietly(RPermitExpirableSemaphore semaphore, String permitId) {
        if (semaphore == null || permitId == null) {
            return;
        }
        try {
            semaphore.release(permitId);
        } catch (Exception e) {
            log.warn("Release tool concurrency permit failed,靠租期自动回收: id={}", permitId, e);
        }
    }

    /** 许可租期：配置缺失或非法时回退缺省值，避免 leaseTime<=0 直接抛异常 */
    private long permitLeaseMs() {
        long lease = properties.getPermitLeaseMs();
        return lease > 0 ? lease : DEFAULT_PERMIT_LEASE_MS;
    }
}