package com.aitdc.runtime.chat;

/**
 * 长耗时工具标记接口。
 *
 * <p>实现该接口的工具回调可以自定义单次调用超时（如派生子 agent 的编排工具，
 * 内部要跑完整的多轮工具循环，远超普通工具 30s 超时）。{@link ToolCallbackEventWrapper}
 * 检测到 delegate 实现本接口时：
 * <ul>
 *   <li>超时改用 {@link #toolTimeoutMs()}，不再用全局 call-timeout-ms；</li>
 *   <li>跳过并发许可申请——编排工具是内部调度，不占用下游接口的并发额度，
 *       且其运行时长远超 Redis 许可租期，占额度只会造成租期空转。</li>
 * </ul>
 */
public interface LongRunningTool {

    /**
     * 该工具允许的最大单次调用时长（毫秒）。
     */
    long toolTimeoutMs();
}
