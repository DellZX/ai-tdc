package com.aitdc.runtime.chat;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 单轮工具调用治理上下文：调用计数 + 同参数结果短路缓存 + 调用指纹历史（循环检测）。
 *
 * <p>2026-10-21 事故防复发：同参数工具调用在单轮内累计 121 次（固定验证歌曲反复查），
 * 被拒重试/失败重查/多子 agent 并行查同一数据全部重复打下游且重复消耗额度。
 * 引入 turn 级结果缓存后，同 {@code (toolName, toolInput)} 的重复调用直接返回上次成功结果。</p>
 *
 * <p>2026-11-11 循环检测分级干预：同参数缓存只能挡住"成功结果的重复查询"，
 * 挡不住"失败重试死循环"与"两接口横跳互锁"。新增调用指纹历史
 * （指纹 = 工具名 + 归一化入参，与缓存 key 同构），供包装器做
 * AA（同指纹连续重复）/AB（两指纹横跳）/多样性（窗口内指纹过少）三级检测。</p>
 *
 * <p>生命周期与作用域：
 * <ul>
 *   <li><b>计数器/指纹历史/干预状态</b>：agent 级独立——主 agent 一份、每个子 agent 各一份
 *       （上限治理与循环模式按 agent 分开判定，子 agent 的合理重复不牵连主 agent）；</li>
 *   <li><b>结果缓存</b>：turn 级共享——主 agent 与所有子 agent 命中同一份，
 *       turn 结束随对象整体丢弃（分钟级生命周期，无需淘汰策略）。</li>
 * </ul>
 * 主 agent 工具与子 agent 工具的 wrapper 都持有本对象，但传入的计数器不同。</p>
 *
 * @author ai-tdc
 * @date 2026-10-22
 */
public class ToolCallGovernance {

    /** 指纹历史最大保留条数：覆盖多样性检测窗口（10）+ AB 检测窗口（4）并留余量 */
    private static final int MAX_FINGERPRINT_HISTORY = 16;

    /** 本 agent 的调用计数器（主/子各自独立） */
    private final AtomicInteger callCount;

    /** turn 级共享缓存：key = 工具名 + 入参，value = 上次成功（截断后）结果 */
    private final ConcurrentHashMap<String, String> resultCache;

    /**
     * 本 agent 的调用指纹历史（时间序，旧→新）。
     * 只记录真实到达执行/缓存短路的调用；被循环检测拦截的调用不记（避免拦截自身续养模式）。
     * call() 可能被并行工具调用并发触发，读写统一加锁。
     */
    private final Deque<String> fingerprintHistory = new ArrayDeque<>();

    /** 已做过 AA 软干预的指纹：同指纹拦截一次后放行（模型坚持视为其确认合理，如轮询/等待） */
    private final Set<String> aaIntervened = new HashSet<>();

    /** 本 agent 本轮是否已做过多样性盘点提示（只提示一次，避免刷屏） */
    private volatile boolean diversityWarned = false;

    public ToolCallGovernance(AtomicInteger callCount, ConcurrentHashMap<String, String> resultCache) {
        this.callCount = callCount;
        this.resultCache = resultCache;
    }

    public AtomicInteger callCount() {
        return callCount;
    }

    /** 查 turn 内同参数已成功的结果；未命中返回 null */
    public String getCachedResult(String cacheKey) {
        return resultCache.get(cacheKey);
    }

    /** 仅成功结果写缓存：失败/超时/限流结果不缓存，允许模型重试 */
    public void putCachedResult(String cacheKey, String result) {
        resultCache.put(cacheKey, result);
    }

    /** 记录一次真实调用指纹（成功/失败都记），超出上限从最旧开始淘汰 */
    public void recordFingerprint(String fingerprint) {
        synchronized (fingerprintHistory) {
            fingerprintHistory.addLast(fingerprint);
            while (fingerprintHistory.size() > MAX_FINGERPRINT_HISTORY) {
                fingerprintHistory.removeFirst();
            }
        }
    }

    /** 取最近 n 条指纹快照（旧→新），不足 n 条返回全部 */
    public List<String> recentFingerprints(int n) {
        synchronized (fingerprintHistory) {
            List<String> all = new ArrayList<>(fingerprintHistory);
            return all.subList(Math.max(0, all.size() - n), all.size());
        }
    }

    /** 当前指纹连续重复次数（历史尾部同指纹连击长度，不含当前待执行调用） */
    public int trailingRepeatCount(String fingerprint) {
        synchronized (fingerprintHistory) {
            int count = 0;
            var iterator = fingerprintHistory.descendingIterator();
            while (iterator.hasNext() && iterator.next().equals(fingerprint)) {
                count++;
            }
            return count;
        }
    }

    /** 该指纹是否已做过 AA 软干预 */
    public boolean isAaIntervened(String fingerprint) {
        synchronized (aaIntervened) {
            return aaIntervened.contains(fingerprint);
        }
    }

    /** 标记该指纹已做过 AA 软干预（拦截一次后放行后续重试） */
    public void markAaIntervened(String fingerprint) {
        synchronized (aaIntervened) {
            aaIntervened.add(fingerprint);
        }
    }

    /** 本 agent 本轮是否已做过多样性盘点提示 */
    public boolean isDiversityWarned() {
        return diversityWarned;
    }

    public void markDiversityWarned() {
        this.diversityWarned = true;
    }
}
