package com.aitdc.runtime.chat;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 长会话压缩配置。
 *
 * <p>触发策略采用「token 预算 + 历史条数」双触发：
 * <ul>
 *   <li>当会话已用 token 达到模型上下文窗口的 {@link #tokenBudgetRatio}（默认 70%）时触发压缩；</li>
 *   <li>当历史条数超过 {@link #triggerThreshold}（条数兜底）时也触发压缩。</li>
 * </ul>
 * 压缩时把前 {@link #compactWindow} 条用 LLM 压为摘要，保留最近 {@link #keepRecent} 条原文。
 * 摘要写入 Redis 缓存避免每轮重算，下次触发条件：新增 history 条数 >= {@link #newTurnsToRecompact}。</p>
 *
 * @author ai-tdc
 * @date 2026-08-17
 */
@Component
@ConfigurationProperties(prefix = "ai.tdc.chat.compaction")
public class ChatHistoryCompactionProperties {

    /** 触发阈值：历史条数超过此值才考虑压缩（条数兜底触发） */
    private int triggerThreshold = 12;

    /** 压缩窗口：每次压缩时取前多少条做摘要 */
    private int compactWindow = 8;

    /** 保留最近 N 条原文不压缩 */
    private int keepRecent = 6;

    /** 自上次压缩后新增多少条再次触发压缩 */
    private int newTurnsToRecompact = 4;

    /** 摘要单条最大字符数（防止超长摘要） */
    private int summaryMaxChars = 1500;

    /** 触发压缩的 token 预算占比（0~1），默认 70% */
    private double tokenBudgetRatio = 0.7;

    /** 估算 token 未命中模型映射时的默认上下文窗口（token 数） */
    private int defaultMaxContextTokens = 204800;

    /**
     * 各模型上下文窗口（token 数）。
     * 模型名对应前端下拉与后端百炼路由：deepseek 系为 1M 窗口，MiniMax-M3 为 1M，
     * ZHIPU/GLM-5.3-Flash 为 1M（2026-10 百炼官方文档），其余（qwen/glm 其他型号/kimi）
     * 未逐一实测，走 defaultMaxContextTokens 兜底。
     */
    private Map<String, Integer> modelMaxContextTokens = modelDefaultContextTokens();

    private static Map<String, Integer> modelDefaultContextTokens() {
        Map<String, Integer> map = new LinkedHashMap<>();
        map.put("deepseek-v4.1-flash", 1000000);
        map.put("deepseek-v4-pro", 1000000);
        map.put("ZHIPU/GLM-5.3-Flash", 1048576);
        map.put("MiniMax/MiniMax-M3", 1000000);
        map.put("MiniMax/MiniMax-M2.7", 204800);
        return map;
    }

    public int getTriggerThreshold() {
        return triggerThreshold;
    }

    public void setTriggerThreshold(int triggerThreshold) {
        this.triggerThreshold = triggerThreshold;
    }

    public int getCompactWindow() {
        return compactWindow;
    }

    public void setCompactWindow(int compactWindow) {
        this.compactWindow = compactWindow;
    }

    public int getKeepRecent() {
        return keepRecent;
    }

    public void setKeepRecent(int keepRecent) {
        this.keepRecent = keepRecent;
    }

    public int getNewTurnsToRecompact() {
        return newTurnsToRecompact;
    }

    public void setNewTurnsToRecompact(int newTurnsToRecompact) {
        this.newTurnsToRecompact = newTurnsToRecompact;
    }

    public int getSummaryMaxChars() {
        return summaryMaxChars;
    }

    public void setSummaryMaxChars(int summaryMaxChars) {
        this.summaryMaxChars = summaryMaxChars;
    }

    public double getTokenBudgetRatio() {
        return tokenBudgetRatio;
    }

    public void setTokenBudgetRatio(double tokenBudgetRatio) {
        this.tokenBudgetRatio = tokenBudgetRatio;
    }

    public int getDefaultMaxContextTokens() {
        return defaultMaxContextTokens;
    }

    public void setDefaultMaxContextTokens(int defaultMaxContextTokens) {
        this.defaultMaxContextTokens = defaultMaxContextTokens;
    }

    public Map<String, Integer> getModelMaxContextTokens() {
        return modelMaxContextTokens;
    }

    public void setModelMaxContextTokens(Map<String, Integer> modelMaxContextTokens) {
        this.modelMaxContextTokens = modelMaxContextTokens;
    }
}
