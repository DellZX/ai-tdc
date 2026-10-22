package com.aitdc.runtime.chat;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 单轮工具调用治理上下文：调用计数 + 同参数结果短路缓存。
 *
 * <p>2026-10-21 事故防复发：同参数工具调用在单轮内累计 121 次（固定验证歌曲反复查），
 * 被拒重试/失败重查/多子 agent 并行查同一数据全部重复打下游且重复消耗额度。
 * 引入 turn 级结果缓存后，同 {@code (toolName, toolInput)} 的重复调用直接返回上次成功结果。</p>
 *
 * <p>生命周期与作用域：
 * <ul>
 *   <li><b>计数器</b>：agent 级独立——主 agent 一份、每个子 agent 各一份（软/硬上限分开治理）；</li>
 *   <li><b>结果缓存</b>：turn 级共享——主 agent 与所有子 agent 命中同一份，
 *       turn 结束随对象整体丢弃（分钟级生命周期，无需淘汰策略）。</li>
 * </ul>
 * 主 agent 工具与子 agent 工具的 wrapper 都持有本对象，但传入的计数器不同。</p>
 *
 * @author ai-tdc
 * @date 2026-10-22
 */
public class ToolCallGovernance {

    /** 本 agent 的调用计数器（主/子各自独立） */
    private final AtomicInteger callCount;

    /** turn 级共享缓存：key = 工具名 + 入参，value = 上次成功（截断后）结果 */
    private final ConcurrentHashMap<String, String> resultCache;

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
}
