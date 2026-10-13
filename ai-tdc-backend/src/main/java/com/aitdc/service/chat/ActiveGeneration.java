package com.aitdc.service.chat;

import reactor.core.Disposable;
import reactor.core.publisher.Sinks;

import com.aitdc.runtime.chat.PreparedChatRuntime;

/**
 * 一轮正在进行的对话生成（内存注册表条目，非持久化对象）。
 *
 * <p>生成与 SSE 连接解耦后，客户端意外断开（切菜单/刷新/负载空闲切断）不再终止生成；
 * 用户主动停止时按 sessionId 从注册表定位本轮生成，精准 dispose 上游并落库半成品。</p>
 *
 * @param sessionId       会话 id
 * @param turnId          本轮 id
 * @param userId          发起用户 id（用于停止时的归属校验）
 * @param upstream        上游 ChatClient 流式订阅（dispose 即终止生成）
 * @param sink            SSE 出口 sink（终止后 complete，避免流悬挂）
 * @param responseBuilder 已生成的回复文本累积器（半成品落库用）
 * @param prepared        运行时准备产物（提取工具调用记录用）
 * @param startedAt       本轮开始时间戳（毫秒）
 * @param model           实际使用的模型名（半成品落库记录用）
 * @param timeline        时间线记录仪（半成品落库时提取段落序列）
 */
record ActiveGeneration(
        String sessionId,
        String turnId,
        Integer userId,
        Disposable upstream,
        Sinks.Many<String> sink,
        StringBuilder responseBuilder,
        PreparedChatRuntime prepared,
        long startedAt,
        String model,
        TurnTimelineBuilder timeline) {
}
