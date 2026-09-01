package com.aitdc.config;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 工具执行治理配置。
 *
 * <p>对标方案 §4.3：工具不只是"给模型调的方法"，而是"有治理属性的运行时能力"。
 * 这里集中管理超时、结果截断、并发限制等可调参数，避免硬编码到代码里。</p>
 *
 * <p>对应 application.yml 配置前缀：{@code ai.tdc.tool}</p>
 *
 * @author ai-tdc
 * @date 2026-08-17
 */
@Component
@ConfigurationProperties(prefix = "ai.tdc.tool")
public class ToolExecutionProperties {

    /** 单次工具调用超时时间（毫秒），超时返回结构化错误，避免整条流卡死。默认 30 秒。 */
    private long callTimeoutMs = 30_000L;

    /** 工具结果最大字符数，超过则截断并追加提示。默认 8000 字符（约 2000 token）。 */
    private int maxResultChars = 8_000;

    /** 工具结果截断时追加的提示语，让模型知道结果被截断。 */
    private String truncationNotice = "\n\n[注：工具返回结果较长，已截断，如需完整数据请缩小查询范围或分页查询]";

    /**
     * 单个工具的最大并发数。
     *
     * <p>按 tool_name 维度限流：同一个工具名同时最多 N 个调用在执行，
     * 避免模型在一次推理中并发触发多个相同工具把下游打爆。
     * 默认 2，设为 0 表示不限制。</p>
     */
    private int maxConcurrentPerTool = 2;

    /**
     * 全局工具调用并发上限。
     *
     * <p>跨所有工具名的总并发数，作为兜底保护，避免单 turn 内同时执行过多工具调用。
     * 默认 8，设为 0 表示不限制。</p>
     */
    private int maxConcurrentTotal = 8;

    /**
     * 获取工具并发 permit 的最大等待时间（毫秒）。
     *
     * <p>超过此时间仍未拿到 permit 视为限流失败，返回 {@code rate_limited} 错误。
     * 默认 5 秒，避免限流时让整条 SSE 流长时间卡住。</p>
     */
    private long acquireTimeoutMs = 5_000L;

    /**
     * Hybrid 分层挂载：直接挂载真实 schema 的高频工具名白名单。
     *
     * <p>白名单内的静态工具以真实 ToolDefinition 直接下发给模型（可原生调用，
     * 省一轮 search_tools 交互）；白名单外的全部工具仍走
     * search_tools / call_tool 元工具按需检索调用。
     * 白名单内的工具同时保留在目录中，call_tool 仍可按名调用（双通道幂等）。
     * 留空则退化为纯元工具模式。</p>
     */
    private List<String> directMountTools = List.of();

    public List<String> getDirectMountTools() {
        return directMountTools;
    }

    public void setDirectMountTools(List<String> directMountTools) {
        this.directMountTools = directMountTools;
    }

    public long getCallTimeoutMs() {
        return callTimeoutMs;
    }

    public void setCallTimeoutMs(long callTimeoutMs) {
        this.callTimeoutMs = callTimeoutMs;
    }

    public int getMaxResultChars() {
        return maxResultChars;
    }

    public void setMaxResultChars(int maxResultChars) {
        this.maxResultChars = maxResultChars;
    }

    public String getTruncationNotice() {
        return truncationNotice;
    }

    public void setTruncationNotice(String truncationNotice) {
        this.truncationNotice = truncationNotice;
    }

    public int getMaxConcurrentPerTool() {
        return maxConcurrentPerTool;
    }

    public void setMaxConcurrentPerTool(int maxConcurrentPerTool) {
        this.maxConcurrentPerTool = maxConcurrentPerTool;
    }

    public int getMaxConcurrentTotal() {
        return maxConcurrentTotal;
    }

    public void setMaxConcurrentTotal(int maxConcurrentTotal) {
        this.maxConcurrentTotal = maxConcurrentTotal;
    }

    public long getAcquireTimeoutMs() {
        return acquireTimeoutMs;
    }

    public void setAcquireTimeoutMs(long acquireTimeoutMs) {
        this.acquireTimeoutMs = acquireTimeoutMs;
    }
}
