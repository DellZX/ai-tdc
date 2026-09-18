package com.aitdc.runtime.chat;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

/**
 * 子 agent 运行控制注册表（按会话维度）。
 *
 * <p>职责单一：记录每个会话正在运行的子 agent id，支撑两类停止：
 * <ul>
 *   <li><b>精准停单个子 agent</b>：前端子 agent 卡片上的「手动终止」按钮 →
 *       stop 接口带 agent_id → 只标记该子 agent 停止；</li>
 *   <li><b>整轮停止联动</b>：用户停整轮对话时，把该会话所有运行中的子 agent 一并标记停止，
 *       避免上游 dispose 后子 agent 还在工具循环里空跑。</li>
 * </ul>
 *
 * <p>停止是"标记式"的：子 agent 的工具包装器在每个工具调用边界检查标记，
 * 命中即中止执行并把"已被用户终止"作为结果回传给主 agent，主 agent 自行决定如何收尾。
 * 不做线程强杀（阻塞中的模型调用无法安全中断），边界中止的粒度对调研场景足够。</p>
 */
@Component
public class SubagentControlService {

    /** sessionId -> 运行中的 agentId 集合 */
    private final ConcurrentHashMap<String, Set<String>> runningAgents = new ConcurrentHashMap<>();

    /** sessionId -> 已被用户停止的 agentId 集合 */
    private final ConcurrentHashMap<String, Set<String>> stoppedAgents = new ConcurrentHashMap<>();

    /** 子 agent 开始运行时注册 */
    public void register(String sessionId, String agentId) {
        runningAgents.computeIfAbsent(sessionId, k -> ConcurrentHashMap.newKeySet()).add(agentId);
    }

    /** 子 agent 结束（无论成败）时注销；两边都空时清理会话条目，避免常驻泄漏 */
    public void unregister(String sessionId, String agentId) {
        Set<String> running = runningAgents.get(sessionId);
        if (running != null) {
            running.remove(agentId);
            if (running.isEmpty()) {
                runningAgents.remove(sessionId, running);
            }
        }
        Set<String> stopped = stoppedAgents.get(sessionId);
        if (stopped != null && running != null && running.isEmpty()) {
            stoppedAgents.remove(sessionId, stopped);
        }
    }

    /** 该子 agent 是否已被用户停止 */
    public boolean isStopped(String sessionId, String agentId) {
        Set<String> stopped = stoppedAgents.get(sessionId);
        return stopped != null && stopped.contains(agentId);
    }

    /** 标记停止单个子 agent；返回 false 表示该 agent 已不在运行（可能已结束） */
    public boolean stopAgent(String sessionId, String agentId) {
        Set<String> running = runningAgents.get(sessionId);
        if (running == null || !running.contains(agentId)) {
            return false;
        }
        stoppedAgents.computeIfAbsent(sessionId, k -> ConcurrentHashMap.newKeySet()).add(agentId);
        return true;
    }

    /** 整轮停止：把该会话全部运行中的子 agent 标记为停止 */
    public void stopAll(String sessionId) {
        Set<String> running = runningAgents.get(sessionId);
        if (running == null || running.isEmpty()) {
            return;
        }
        stoppedAgents.computeIfAbsent(sessionId, k -> ConcurrentHashMap.newKeySet()).addAll(running);
    }

    /** 会话删除时清理全部状态 */
    public void clearSession(String sessionId) {
        runningAgents.remove(sessionId);
        stoppedAgents.remove(sessionId);
    }
}
