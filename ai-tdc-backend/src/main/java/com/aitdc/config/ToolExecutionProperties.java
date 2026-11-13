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

    /**
     * 工具结果最大字符数，超过则截断并追加提示。全局 50000（约 1.2 万 token）：
     * 明细列表类接口（无分页、百余条全字段 JSON）一次性全量返回，避免静默截断
     * 导致模型拿半截数据算错（2026-10-20 事故）；偶发超限由结构化截断元信息兜底。
     */
    private int maxResultChars = 50_000;

    /** 工具结果截断时追加的提示语，让模型知道结果被截断。 */
    private String truncationNotice = "\n\n[注：工具返回结果较长，已截断，如需完整数据请缩小查询范围或分页查询]";

    /**
     * 单个工具的最大并发数（全集群共享额度）。
     *
     * <p>按 tool_name 维度限流：同名工具同时在执行的调用数上限，
     * 避免模型在一次推理中并发触发多个相同工具把下游打爆。
     * 该额度存在 Redis 中，全部 ai-tdc 实例共用同一份，不是"每台实例 N 个"。
     * 默认 16，设为 0 表示不限制。</p>
     */
    private int maxConcurrentPerTool = 16;

    /**
     * 全局工具调用并发上限（全集群共享额度）。
     *
     * <p>跨所有工具名的总并发数，作为兜底保护，避免高峰期同时执行过多工具调用。
     * 默认 32，设为 0 表示不限制。</p>
     */
    private int maxConcurrentTotal = 32;

    /**
     * 获取工具并发 permit 的最大等待时间（毫秒）。
     *
     * <p>超过此时间仍未拿到 permit 视为真限流，返回 {@code rate_limited} 错误。
     * 默认 2 秒，避免限流时让整条 SSE 流长时间卡住。</p>
     */
    private long acquireTimeoutMs = 2_000L;

    /**
     * 并发许可的最长租期（毫秒）。
     *
     * <p>许可到期后由 Redis 自动回收：即使实例崩溃或释放逻辑漏掉，
     * 额度也不会被永久占用（这是相对本地信号量的关键改进）。
     * 必须大于单次工具调用超时 {@link #callTimeoutMs} 才有可能自然过期，
     * 默认 60 秒。</p>
     */
    private long permitLeaseMs = 60_000L;

    /**
     * 单轮对话工具调用数软上限。
     *
     * <p>达到后给模型追加"尽快收尾"提示，引导模型收敛总结，避免无限循环推理导致超长静默。
     * 默认 30 次：常规调研 10~30 次足够，30 次仍远未收敛说明模型已陷入低效循环。</p>
     */
    private int toolCallWarnThreshold = 30;

    /**
     * 单轮对话工具调用数硬上限。
     *
     * <p>超过后拒绝执行工具调用并返回结构化错误，强制模型基于已有结果直接给出最终回答
     * （带已完成子结果交付）。默认 60 次（0 表示不限制）：仅做失控兜底，常规失控
     * 由循环检测分级干预（AA/AB/多样性）先行处置，正常长调研触不到该值。</p>
     */
    private int maxToolCallsPerTurn = 60;

    /**
     * 循环检测分级干预总开关。
     *
     * <p>开启后按调用行为模式（指纹=工具名+归一化参数）识别失控循环并分级处置：
     * AA 同指纹连续重复→软干预、AB 两指纹横跳→硬打断、多样性停滞→盘点提示；
     * 硬上限只做最后兜底。默认开启。</p>
     */
    private boolean loopDetectionEnabled = true;

    /**
     * AA 模式阈值：同一指纹连续调用达到该次数后，下一次同指纹调用被拦截，
     * 注入反思提示（参数是否错误/是否换接口），模型坚持重试一次后放行。默认 3。
     */
    private int loopAaRepeatThreshold = 3;

    /**
     * AB 模式阈值：最近 2×该值 次调用仅两种指纹交替出现（A→B→A→B…）达到该轮数后，
     * 当前调用被硬打断，要求模型停止重试重新规划。默认 2 轮（即最近 4 次）。
     */
    private int loopAbAlternationRounds = 2;

    /**
     * 多样性检测滑动窗口大小：最近 N 次调用中不同指纹数低于 {@link #loopDiversityMinDistinct}
     * 时，给结果追加一次盘点提示（每个 agent 每轮最多提示一次）。默认 10。
     */
    private int loopDiversityWindow = 10;

    /**
     * 多样性检测下限：滑动窗口内不同指纹少于该值视为调用模式停滞。默认 3。
     */
    private int loopDiversityMinDistinct = 3;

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

    /**
     * 单轮对话允许派生的子 agent 数量上限（dispatch_research_subagent 一次调用的 subtasks 上限）。
     *
     * <p>超过上限的子任务会被拒绝并提示模型自行收敛。默认 4：
     * 并行子 agent 每个都是完整的模型调用循环，过多会成倍放大 token 与下游接口压力。</p>
     */
    private int maxSubagentsPerTurn = 4;

    /**
     * 单个子 agent 的工具调用次数上限（与主 agent 的 maxToolCallsPerTurn 分开计数）。
     *
     * <p>子 agent 只做独立子任务的信息收集，20 次足够覆盖典型调研分支；
     * 达到上限后强制子 agent 基于已有信息输出摘要。默认 20，0 表示不限制。</p>
     */
    private int subagentMaxToolCalls = 20;

    /**
     * dispatch_research_subagent 编排工具的整体超时（毫秒）。
     *
     * <p>该工具内部要等所有并行子 agent 跑完各自的工具循环，远超普通工具 30s 上限，
     * 通过 {@link com.aitdc.runtime.chat.LongRunningTool} 标记接口生效。默认 10 分钟。</p>
     */
    private long subagentTimeoutMs = 600_000L;

    public List<String> getDirectMountTools() {
        return directMountTools;
    }

    public void setDirectMountTools(List<String> directMountTools) {
        this.directMountTools = directMountTools;
    }

    public int getMaxSubagentsPerTurn() {
        return maxSubagentsPerTurn;
    }

    public void setMaxSubagentsPerTurn(int maxSubagentsPerTurn) {
        this.maxSubagentsPerTurn = maxSubagentsPerTurn;
    }

    public int getSubagentMaxToolCalls() {
        return subagentMaxToolCalls;
    }

    public void setSubagentMaxToolCalls(int subagentMaxToolCalls) {
        this.subagentMaxToolCalls = subagentMaxToolCalls;
    }

    public long getSubagentTimeoutMs() {
        return subagentTimeoutMs;
    }

    public void setSubagentTimeoutMs(long subagentTimeoutMs) {
        this.subagentTimeoutMs = subagentTimeoutMs;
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

    public long getPermitLeaseMs() {
        return permitLeaseMs;
    }

    public void setPermitLeaseMs(long permitLeaseMs) {
        this.permitLeaseMs = permitLeaseMs;
    }

    public int getToolCallWarnThreshold() {
        return toolCallWarnThreshold;
    }

    public void setToolCallWarnThreshold(int toolCallWarnThreshold) {
        this.toolCallWarnThreshold = toolCallWarnThreshold;
    }

    public int getMaxToolCallsPerTurn() {
        return maxToolCallsPerTurn;
    }

    public void setMaxToolCallsPerTurn(int maxToolCallsPerTurn) {
        this.maxToolCallsPerTurn = maxToolCallsPerTurn;
    }

    public boolean isLoopDetectionEnabled() {
        return loopDetectionEnabled;
    }

    public void setLoopDetectionEnabled(boolean loopDetectionEnabled) {
        this.loopDetectionEnabled = loopDetectionEnabled;
    }

    public int getLoopAaRepeatThreshold() {
        return loopAaRepeatThreshold;
    }

    public void setLoopAaRepeatThreshold(int loopAaRepeatThreshold) {
        this.loopAaRepeatThreshold = loopAaRepeatThreshold;
    }

    public int getLoopAbAlternationRounds() {
        return loopAbAlternationRounds;
    }

    public void setLoopAbAlternationRounds(int loopAbAlternationRounds) {
        this.loopAbAlternationRounds = loopAbAlternationRounds;
    }

    public int getLoopDiversityWindow() {
        return loopDiversityWindow;
    }

    public void setLoopDiversityWindow(int loopDiversityWindow) {
        this.loopDiversityWindow = loopDiversityWindow;
    }

    public int getLoopDiversityMinDistinct() {
        return loopDiversityMinDistinct;
    }

    public void setLoopDiversityMinDistinct(int loopDiversityMinDistinct) {
        this.loopDiversityMinDistinct = loopDiversityMinDistinct;
    }
}
