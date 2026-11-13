package com.aitdc.runtime.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.ToolCallback;

import com.aitdc.config.ToolExecutionProperties;
import com.aitdc.context.AuthContextHolder;
import com.aitdc.context.ChatContextHolder;
import com.aitdc.model.ToolCallRecord;
import com.aitdc.service.chat.SessionEventService;
import com.aitdc.service.mcp.McpToolLogService;
import com.aitdc.util.ControlCharSanitizer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import reactor.core.publisher.Sinks;

/**
 * 工具回调事件包装器：在调用工具前后发送 SSE 事件，并记录调用历史。
 *
 * <p>关键设计：
 * <ol>
 *   <li><b>认证上下文</b>：调用工具前会把本次请求的认证信息重新写入 {@link AuthContextHolder}
 *       （ThreadLocal），调用结束清理。即便 Spring AI 在 Reactor 异步线程下调用工具，
 *       认证信息也不会丢失。</li>
 *   <li><b>超时控制</b>：通过 {@code CompletableFuture.supplyAsync + get(timeout)} 限制单次工具调用时长，
 *       超时返回结构化错误，避免下游挂掉时整条流卡死。</li>
 *   <li><b>并发限流</b>：通过 {@link ToolConcurrencyLimiter} 按 tool_name 维度限流 + 全局兜底，
 *       额度由 Redis 跨实例共享；申请结果分三态（拿到 / 真限流 / 被中断），
 *       分别返回 {@code rate_limited} 与 {@code interrupted}，避免错误归因失真。</li>
 *   <li><b>结果截断</b>：超过 {@link ToolExecutionProperties#getMaxResultChars()} 字符时截断并追加提示，
 *       防止 center-data 大返回打爆模型 token。</li>
 *   <li><b>结构化错误</b>：失败时返回 {@code {"error_code":"...","error_message":"...","tool_name":"..."}}
 *       而不是裸字符串，便于模型和事件流识别。</li>
 * </ol>
 *
 * @author ai-tdc
 * @date 2026-08-04
 */
public class ToolCallbackEventWrapper implements ToolCallback {

    private static final Logger log = LoggerFactory.getLogger(ToolCallbackEventWrapper.class);

    private final ToolCallback delegate;
    private final Sinks.Many<String> sink;
    private final ObjectMapper objectMapper;
    private final SessionEventService sessionEventService;
    private final McpToolLogService mcpToolLogService;
    private final ToolExecutionProperties toolProperties;
    private final ToolConcurrencyLimiter concurrencyLimiter;
    // 子 agent 运行控制注册表：子 agent 工具在每个调用边界检查是否被用户手动终止（主 agent 工具可为 null）
    private final SubagentControlService subagentControlService;
    // 单轮共享的调用治理上下文：计数器（agent 级独立）+ 同参数结果缓存（turn 级共享），
    // 用于软上限（提示收尾）与硬上限（拒绝执行）治理，以及重复调用短路
    private final ToolCallGovernance governance;
    // 本 wrapper 所属的子 agent id（主 agent 的工具为 null）；事件流据此把工具调用归到对应子 agent 卡片
    private final String agentId;
    // 单轮硬上限覆盖值：子 agent 的工具用独立的小上限（如 20），0=用全局 maxToolCallsPerTurn
    private final int maxToolCallsOverride;
    private final String sessionId;
    private final String turnId;
    // 认证上下文：每次工具调用前会重新写入 AuthContextHolder
    private final String bearerToken;
    private final String userEmail;
    private final Integer userId;
    // 悬浮球功能点 key：human_bridge 等工具据此定位功能点配置（随会话上下文注入）
    private final String fabActionKey;
    // 并发限流生效后，同一 wrapper 的 call() 可能在多线程并发进入，必须用线程安全容器
    private final List<ToolCallRecord> records = java.util.Collections.synchronizedList(new ArrayList<>());
    // 硬上限拒后短路标志：本 wrapper 首次返回 tool_call_limit 错误后置位，
    // 后续调用直接返回同一条错误（不 increment、不落库、不进事件流），
    // 消除模型被拒后同毫秒连发 N 次调用造成的空转与日志噪声（2026-10-21 事故实测 3 连发）
    private volatile boolean limitRejected = false;

    public ToolCallbackEventWrapper(ToolCallback delegate, Sinks.Many<String> sink,
                                    ObjectMapper objectMapper, SessionEventService sessionEventService,
                                    McpToolLogService mcpToolLogService, ToolExecutionProperties toolProperties,
                                    ToolConcurrencyLimiter concurrencyLimiter,
                                    ToolCallGovernance governance,
                                    String sessionId, String turnId,
                                    String bearerToken, String userEmail,
                                    Integer userId, String fabActionKey) {
        this(delegate, sink, objectMapper, sessionEventService, mcpToolLogService, toolProperties,
            concurrencyLimiter, null, governance, null, 0, sessionId, turnId, bearerToken, userEmail, userId, fabActionKey);
    }

    /** 完整构造：子 agent 的工具包装器传 agentId 与独立调用上限；主 agent 工具用上面的短构造 */
    public ToolCallbackEventWrapper(ToolCallback delegate, Sinks.Many<String> sink,
                                    ObjectMapper objectMapper, SessionEventService sessionEventService,
                                    McpToolLogService mcpToolLogService, ToolExecutionProperties toolProperties,
                                    ToolConcurrencyLimiter concurrencyLimiter,
                                    SubagentControlService subagentControlService,
                                    ToolCallGovernance governance,
                                    String agentId, int maxToolCallsOverride,
                                    String sessionId, String turnId,
                                    String bearerToken, String userEmail,
                                    Integer userId, String fabActionKey) {
        this.delegate = delegate;
        this.sink = sink;
        this.objectMapper = objectMapper;
        this.sessionEventService = sessionEventService;
        this.mcpToolLogService = mcpToolLogService;
        this.toolProperties = toolProperties;
        this.concurrencyLimiter = concurrencyLimiter;
        this.subagentControlService = subagentControlService;
        this.governance = governance;
        this.agentId = agentId;
        this.maxToolCallsOverride = maxToolCallsOverride;
        this.sessionId = sessionId;
        this.turnId = turnId;
        this.bearerToken = bearerToken;
        this.userEmail = userEmail;
        this.userId = userId;
        this.fabActionKey = fabActionKey;
    }

    @Override
    public ToolDefinition getToolDefinition() {
        return delegate.getToolDefinition();
    }

    @Override
    public String call(String toolInput) {
        String toolName = getToolDefinition().name();
        long startedAt = System.currentTimeMillis();
        int hardLimit = maxToolCallsOverride > 0 ? maxToolCallsOverride : toolProperties.getMaxToolCallsPerTurn();
        // 拒后短路：首次硬上限拒绝后，后续调用不再 increment/落库/进事件流，直接返回同一条错误，
        // 让模型立刻拿到"最终结果"停止重试（避免被拒调用继续空耗模型推理轮次）
        if (limitRejected) {
            return buildErrorJson(toolName, "tool_call_limit", buildHardLimitMessage(hardLimit));
        }
        // turn 内同参数短路缓存：命中直接返回上次成功结果，不 increment、不落库、不执行下游，
        // 消除模型被拒后重试/失败重查/多子 agent 并行查同一数据的重复消耗（2026-10-21 事故实测同参数 121 次）
        String cacheKey = buildCacheKey(toolName, toolInput);
        String cached = governance.getCachedResult(cacheKey);
        if (cached != null) {
            log.info("Tool call hit turn cache: {}, agentId={}", toolName, agentId);
            emitEvent(toolName, "cached", toolInput, "[本轮内相同参数调用，已直接返回上次结果]");
            return cached + "\n\n[系统提示：本轮内已有相同参数调用，上方为上次结果，请勿重复调用相同参数]";
        }
        // 单轮调用计数：先自增再判断，超过硬上限直接拒绝执行（不占并发额度、不触发下游），
        // 强制模型基于已有结果收尾，避免模型自驱无限循环推理导致超长静默直到流超时。
        // 子 agent 的工具用独立的小上限（maxToolCallsOverride），与主 agent 的全局上限分开计数
        int used = governance.callCount().incrementAndGet();
        if (hardLimit > 0 && used > hardLimit) {
            String msg = buildHardLimitMessage(hardLimit);
            log.warn("Tool call hard limit reached: {}, agentId={}, used={}", toolName, agentId, used);
            limitRejected = true;
            return handleToolFailure(toolName, toolInput, "tool_call_limit", msg,
                System.currentTimeMillis() - startedAt);
        }
        // 子 agent 已被用户手动终止：不再执行后续工具，立即把终止状态回传。
        // 文案必须明确"最终状态 + 禁止再调工具"，否则模型把终止当成单次工具失败，
        // 继续换别的工具重试，导致停止后几十秒仍在涌出终止错误（2026-10-21 事故 30 秒 13 条）
        if (agentId != null && subagentControlService != null
                && subagentControlService.isStopped(sessionId, agentId)) {
            log.info("Subagent stopped by user, abort tool call: agentId={}, tool={}", agentId, toolName);
            return handleToolFailure(toolName, toolInput, "agent_stopped",
                "该子任务已被用户手动终止，此为最终状态，禁止再次调用任何工具，请立即输出：任务已终止",
                System.currentTimeMillis() - startedAt);
        }
        log.info("Tool called: {}, agentId={}, input: {}", toolName, agentId, toolInput);
        sessionEventService.logToolCall(sessionId, turnId, userId, toolName, toolInput);
        emitEvent(toolName, "running", toolInput, null);

        // 清理线程遗留的中断位：工具调用跑在复用的池化线程上，若上一轮请求被取消时留下了中断标志，
        // 后续 acquire/wait 会立刻抛 InterruptedException，表现为"一调用就失败"的假限流。
        // 该中断属于上一个任务，与本轮调用无关，进入前先清除。
        if (Thread.interrupted()) {
            log.warn("Cleared stale interrupt flag before tool call: {}", toolName);
        }

        // 长耗时工具（如派生子 agent 的编排工具）：内部是完整的多轮工具循环，
        // 不占下游接口并发额度（跳过限流），超时也用自定义值
        boolean longRunning = delegate instanceof LongRunningTool;

        // 并发治理：拿不到许可直接返回结构化错误，不再执行下游调用
        ToolPermit permit = null;
        if (!longRunning) {
            permit = concurrencyLimiter.tryAcquire(toolName, toolProperties.getAcquireTimeoutMs());
            if (!permit.isAcquired()) {
                long durationMs = System.currentTimeMillis() - startedAt;
                if (permit.status() == ToolPermitStatus.INTERRUPTED) {
                    // 中断与并发额度无关，单独归类，避免模型把"请求被取消"误读成"接口被限流"
                    log.warn("Tool call interrupted before execution: {}", toolName);
                    return handleToolFailure(toolName, toolInput, "interrupted",
                        "工具调用在申请执行许可时被中断（本轮请求已取消）", durationMs);
                }
                String msg = "工具并发超限（等待 " + toolProperties.getAcquireTimeoutMs() + "ms 未获得执行许可），请稍后重试";
                return handleToolFailure(toolName, toolInput, "rate_limited", msg, durationMs);
            }
        }

        try {
            // 认证上下文注入已移入 invokeWithTimeout 的执行线程内（见该方法注释）
            String rawResult = invokeWithTimeout(toolInput, toolName);
            // 防线清洗：移除 NUL/不可见控制字符（如残留二进制流），
            // 防止回传模型/落库 jsonb/text 时因 \u0000 报错
            rawResult = ControlCharSanitizer.sanitize(rawResult);
            String truncated = truncateResult(rawResult, toolName);
            long durationMs = System.currentTimeMillis() - startedAt;
            // proposeWidget/deleteWidget 的结果（提案类 JSON）是前端确认卡的数据源，
            // 必须全量下发与落库；走 200 字符摘要会把 JSON 截成非法串，
            // 前端 parse 失败静默跳过，表现为"确认卡不渲染"
            boolean proposalTool = "proposeWidget".equals(toolName) || "deleteWidget".equals(toolName);
            String summary = proposalTool ? truncated : buildSummary(truncated);
            log.info("Tool result: {}, status: success, length: {}/{}",
                toolName, truncated != null ? truncated.length() : 0,
                rawResult != null ? rawResult.length() : 0);
            emitEvent(toolName, "success", null, summary);
            addRecord(toolName, toolInput, summary, "success", durationMs);
            // fullResult 记录模型实际所见（max-result-chars 截断口径），供 grounding 数字溯源/工具摘要使用；
            // 仅成功路径记录，失败结果无需溯源
            records.get(records.size() - 1).setFullResult(truncated);
            // 成功结果写入 turn 级缓存：同参数的后续调用（含其他子 agent）直接短路返回
            governance.putCachedResult(cacheKey, truncated);
            logToolTrace(toolName, toolInput, summary, "success", durationMs, null);
            sessionEventService.logToolResult(
                sessionId, turnId, userId, toolName, "success", summary, durationMs, null
            );
            // 软上限提示只追加到返回给模型的正文，不进事件流/记录，避免污染前端展示
            return appendSoftLimitNotice(truncated, used);
        } catch (TimeoutException e) {
            long durationMs = System.currentTimeMillis() - startedAt;
            String msg = "工具调用超时（>" + durationMs + "ms）";
            log.warn("Tool timeout: {}, durationMs={}", toolName, durationMs);
            return handleToolFailure(toolName, toolInput, "timeout", msg, durationMs);
        } catch (ExecutionException e) {
            long durationMs = System.currentTimeMillis() - startedAt;
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            String errorMsg = cause.getMessage() != null ? cause.getMessage() : "未知工具执行异常";
            log.error("Tool error: {}, error: {}", toolName, errorMsg, cause);
            return handleToolFailure(toolName, toolInput, "execution_error", errorMsg, durationMs);
        } catch (InterruptedException e) {
            // 不重设中断位：线程会被池化复用，重设会让后续调用全部立刻中断，形成自激失败
            long durationMs = System.currentTimeMillis() - startedAt;
            log.warn("Tool interrupted: {}", toolName);
            return handleToolFailure(toolName, toolInput, "interrupted", "工具调用被中断", durationMs);
        } catch (RuntimeException e) {
            long durationMs = System.currentTimeMillis() - startedAt;
            String errorMsg = e.getMessage() != null ? e.getMessage() : "未知工具执行异常";
            log.error("Tool error: {}, error: {}", toolName, errorMsg, e);
            return handleToolFailure(toolName, toolInput, "execution_error", errorMsg, durationMs);
        } finally {
            // 无论成功失败都要释放并发许可，否则会造成许可泄漏
            concurrencyLimiter.release(toolName, permit);
        }
    }

    /**
     * 带超时地执行工具调用。
     *
     * <p>用 {@link CompletableFuture#supplyAsync} 在 ForkJoinPool 上执行实际工具调用，
     * 主线程通过 {@link CompletableFuture#get(long, TimeUnit)} 限时等待。
     * 超时不强制中断后台任务（工具调用可能已下发到下游），但本次结果以 timeout 错误返回。</p>
     *
     * <p>认证上下文注入必须在 supplyAsync 的 lambda 内执行：AuthContextHolder 基于 ThreadLocal，
     * 在 wrapper 线程上 populate 不会被 ForkJoinPool 的执行线程看到（曾导致工具调用
     * 不带任何认证头访问 center-data 而 401）。ForkJoinPool 线程会被复用，finally 中必须清理。</p>
     */
    private String invokeWithTimeout(String toolInput, String toolName) throws TimeoutException, ExecutionException, InterruptedException {
        // 长耗时工具（如派生子 agent 的编排工具）用自定义超时：内部跑完整多轮工具循环，
        // 远超普通工具的 30s 上限
        long timeoutMs = delegate instanceof LongRunningTool longRunning
            ? longRunning.toolTimeoutMs()
            : toolProperties.getCallTimeoutMs();
        CompletableFuture<String> future = CompletableFuture.supplyAsync(() -> {
            populateAuthContext();
            try {
                return delegate.call(toolInput);
            } finally {
                AuthContextHolder.clear();
                ChatContextHolder.clear();
            }
        });
        return future.get(timeoutMs, TimeUnit.MILLISECONDS);
    }

    /**
     * 截断工具结果，超过全局预算时返回带结构化元信息的截断结果。
     *
     * <p>截断显式告知（2026-10-20 事故防复发）：JSON 响应截断时解析原文提取
     * total/列表长度/可用字段清单，包装为合法 JSON（partial_result 存截断原文），
     * 模型据此知道数据不完整并可带 fields 参数裁剪重试；此前静默 substring 导致
     * 模型误把半截列表当全量算排名。非 JSON 文本沿用追加提示的旧模式。</p>
     */
    private String truncateResult(String result, String toolName) {
        if (result == null) {
            return null;
        }
        int max = toolProperties.getMaxResultChars();
        if (result.length() <= max) {
            return result;
        }
        String head = result.substring(0, max);
        String structured = buildTruncatedJson(result, head);
        if (structured != null) {
            return structured;
        }
        return head + toolProperties.getTruncationNotice();
    }

    /**
     * 把超长 JSON 结果包装为带截断元信息的合法 JSON：
     * partial_result 字符串字段存截断原文，另附 total/列表长度/可用字段清单与重试引导。
     * 解析失败（非 JSON 结果）返回 null，由调用方退回纯文本截断提示。
     */
    private String buildTruncatedJson(String fullResult, String head) {
        try {
            JsonNode root = objectMapper.readTree(fullResult);
            if (!root.isObject()) {
                return null;
            }
            ObjectNode wrapped = objectMapper.createObjectNode();
            wrapped.put("truncated", true);
            wrapped.put("total_chars", fullResult.length());

            // 业务总数：center-data 主流响应为 {code, msg, data:{total, list}}
            JsonNode totalNode = root.path("data").path("total");
            if (totalNode.isNumber()) {
                wrapped.put("data_total", totalNode.asInt());
            }

            // 列表长度与首元素字段清单：模型据此知道完整数据规模、可传 fields 精准裁剪重试
            JsonNode listNode = findObjectArrayList(root);
            if (listNode != null && listNode.size() > 0) {
                wrapped.put("list_size", listNode.size());
                JsonNode first = listNode.get(0);
                if (first.isObject()) {
                    ArrayNode fields = wrapped.putArray("available_fields");
                    first.fieldNames().forEachRemaining(fields::add);
                }
            }

            wrapped.put("hint", "结果超过字符预算已截断，partial_result 仅为开头片段。"
                + "可传 fields 参数只保留需要的字段后重试以获取完整列表，或收窄查询条件/按维度拆分查询");
            wrapped.put("partial_result", head);
            return objectMapper.writeValueAsString(wrapped);
        } catch (Exception e) {
            // 非 JSON（纯文本/HTML 等）无法提取元信息，退回纯文本截断提示
            return null;
        }
    }

    /** 查找结果中元素为对象的数组节点：优先 data.list，其次顶层 list，最后递归查找 */
    private JsonNode findObjectArrayList(JsonNode root) {
        JsonNode candidate = root.path("data").path("list");
        if (candidate.isArray() && candidate.size() > 0 && candidate.get(0).isObject()) {
            return candidate;
        }
        candidate = root.path("list");
        if (candidate.isArray() && candidate.size() > 0 && candidate.get(0).isObject()) {
            return candidate;
        }
        return findObjectArrayDeep(root, 0);
    }

    /** 深度优先找第一个元素为对象的数组节点（限深 4 层，防大 JSON 全树深遍历） */
    private JsonNode findObjectArrayDeep(JsonNode node, int depth) {
        if (node == null || depth > 4) {
            return null;
        }
        if (node.isArray()) {
            return node.size() > 0 && node.get(0).isObject() ? node : null;
        }
        if (node.isObject()) {
            for (JsonNode child : node) {
                JsonNode hit = findObjectArrayDeep(child, depth + 1);
                if (hit != null) {
                    return hit;
                }
            }
        }
        return null;
    }

    /**
     * 达到单轮软上限后，给返回给模型的结果追加"尽快收尾"提示。
     *
     * <p>软上限到硬上限之间的每次调用都持续提醒（提示很短，token 开销可忽略），
     * 模型对持续性提醒的收敛响应明显好于一次性提醒。仅追加正文，不动事件流与调用记录。</p>
     *
     * <p>2026-10-21 事故修复：软/硬上限都必须取"本 wrapper 实际生效的硬上限"派生，
     * 而非全局配置值——子 agent 用 override 小上限（如 30）时，旧逻辑取全局 warn=45，
     * 计数到 30 就被硬拒，软提醒永远不触发，模型全程没有收尾压力直接撞死（20 次超限的主因）。
     * 软上限 = 实际硬上限 * 3/4（向下取整），保证子 agent 也有约 1/4 的收尾缓冲。</p>
     */
    private String appendSoftLimitNotice(String result, int used) {
        int hard = maxToolCallsOverride > 0 ? maxToolCallsOverride : toolProperties.getMaxToolCallsPerTurn();
        int warn = hard * 3 / 4;
        if (result == null || hard <= 0 || used < warn || used > hard) {
            return result;
        }
        return result + "\n\n[系统提示：本轮工具调用已用 " + used + "/" + hard
            + " 次，请尽快汇总已有信息给出最终回答，避免继续调用工具]";
    }

    /** 硬上限拒绝文案：按 agent 维度区分，并明确"禁止再调工具、直接输出最终回答" */
    private String buildHardLimitMessage(int hardLimit) {
        return agentId != null
            ? "该子任务工具调用已达上限（" + hardLimit + "次），此错误为最终结果，禁止再次调用任何工具，请立即汇总已有信息输出最终结果"
            : "本轮工具调用已达上限（" + hardLimit + "次），此错误为最终结果，禁止再次调用任何工具，请立即基于已获取的信息直接给出最终回答";
    }

    /**
     * 统一处理工具调用失败：发送 SSE 错误事件、记录历史、写事件流、返回结构化错误 JSON。
     *
     * @return 结构化错误 JSON 字符串，会作为工具结果回传给模型
     */
    private String handleToolFailure(String toolName, String toolInput, String errorCode,
                                     String errorMessage, long durationMs) {
        // 下游异常消息可能带控制字符（如响应体片段），落库前同样清洗
        errorMessage = ControlCharSanitizer.sanitize(errorMessage);
        String errorJson = buildErrorJson(toolName, errorCode, errorMessage);
        // 广播到聊天面板的文案人话化：业务用户不需要看 ClickHouse 原始报错；
        // 模型收到的 errorJson 仍保留原始错误（供自修闭环），两者互不影响
        emitEvent(toolName, "error", null, humanizeToolErrorForFrontend(errorMessage));
        addRecord(toolName, toolInput, errorMessage, "error", durationMs);
        logToolTrace(toolName, toolInput, errorMessage, "error", durationMs, errorMessage);
        sessionEventService.logToolResult(
            sessionId, turnId, userId, toolName, "error", errorMessage, durationMs, errorMessage
        );
        return errorJson;
    }

    /**
     * 面向前端的工具错误文案人话化：按错误特征映射为业务可读提示。
     * AI 自修闭环内的中间失败（提案试错）属于正常过程，文案统一带"AI 正在自动修正"语义，
     * 避免用户把中间态误判为最终失败。
     */
    private String humanizeToolErrorForFrontend(String errorMessage) {
        if (errorMessage == null || errorMessage.isBlank()) {
            return "工具执行失败，AI 正在处理";
        }
        if (errorMessage.contains("Code: 62") || errorMessage.contains("SYNTAX_ERROR")) {
            return "AI 生成的查询语句存在语法问题，AI 正在自动修正后重试";
        }
        if (errorMessage.contains("Code: 47") || errorMessage.contains("Missing columns")) {
            return "查询引用的数据列不存在，AI 正在自动修正后重试";
        }
        if (errorMessage.contains("禁止自带 LIMIT")) {
            return "提案 SQL 违反了看板规范（自带 LIMIT），AI 正在自动修正后重试";
        }
        if (errorMessage.contains("defaultOrderBy 格式非法")) {
            return "默认排序字段格式不符合规范，AI 正在自动修正后重试";
        }
        if (errorMessage.contains("ClickHouse 执行失败") || errorMessage.contains("超时")
                || errorMessage.contains("timeout")) {
            return "数据查询失败，AI 正在自动修正后重试";
        }
        return errorMessage;
    }

    /**
     * 构造结构化错误 JSON。
     * <p>不再返回裸 {@code {"error":"..."}} 字符串，改为带 error_code/error_message/tool_name 的 JSON，
     * 让模型能区分"业务失败"和"系统失败"，事件流也能据此分类统计。</p>
     */
    private String buildErrorJson(String toolName, String errorCode, String errorMessage) {
        try {
            var node = objectMapper.createObjectNode();
            node.put("error_code", errorCode);
            node.put("error_message", errorMessage != null ? errorMessage : "未知错误");
            node.put("tool_name", toolName);
            return objectMapper.writeValueAsString(node);
        } catch (Exception ignored) {
            // 兜底：JSON 序列化失败时返回最小错误结构
            log.warn("serialize error json failed,不影响主流程", ignored);
            return "{\"error_code\":\"" + errorCode + "\",\"error_message\":\"" + errorMessage + "\"}";
        }
    }

    /**
     * 把本次请求的认证信息写入当前线程的 AuthContextHolder。
     *
     * <p>Reactor 在异步线程池里执行工具调用，原 HTTP 请求线程的 ThreadLocal 不会自动传递。
     * 这里在调用前显式注入，调用结束在 finally 中清理。</p>
     */
    private void populateAuthContext() {
        if (userId != null) {
            AuthContextHolder.setUserId(userId);
        }
        if (bearerToken != null) {
            AuthContextHolder.setBearerToken(bearerToken);
        }
        if (userEmail != null) {
            AuthContextHolder.setUserEmail(userEmail);
        }
        // 会话上下文：文档生成等工具需要用它把产物关联到 session/turn
        if (sessionId != null) {
            ChatContextHolder.setSessionId(sessionId);
        }
        if (turnId != null) {
            ChatContextHolder.setTurnId(turnId);
        }
        // 悬浮球功能点上下文：human_bridge 等工具据此定位功能点配置
        if (fabActionKey != null) {
            ChatContextHolder.setFabActionKey(fabActionKey);
        }
    }

    public List<ToolCallRecord> getToolCallRecords() {
        return records;
    }

    private void addRecord(String name, String args, String result, String status, long durationMs) {
        ToolCallRecord record = new ToolCallRecord();
        record.setName(name);
        record.setArgs(args);
        record.setResult(result);
        record.setStatus(status);
        record.setDurationMs(durationMs);
        records.add(record);
    }

    private void logToolTrace(String toolName, String toolInput, String outputResult,
                              String status, long durationMs, String errorMessage) {
        String caller = userEmail != null ? userEmail : (userId == null ? null : String.valueOf(userId));
        // 传入 session/turn + agentId（子 agent 调用非空），把工具完整执行日志与某轮对话关联，
        // 并支持主/子 agent 调用精确归因（2026-10-21 事故排查缺口），供"依据绑定"排查
        mcpToolLogService.log(toolName, toolInput, outputResult, status, durationMs, caller, errorMessage,
            sessionId, turnId, agentId);
    }

    private String buildSummary(String result) {
        if (result == null) return null;
        return result.length() > 200 ? result.substring(0, 200) + "..." : result;
    }

    /**
     * 构建 turn 缓存 key：JSON 参数先规范化（对象键按字典序递归排序）再拼接。
     *
     * <p>直接用原始 toolInput 拼接时，模型重新生成的同参数调用 JSON 字段顺序往往不同
     * （实测 2026-10-22：{"tsid":...,"sp_id_arr":...} vs {"end_date":...,"tsid":...}），
     * 字符串不等 → 缓存 miss → 同参数仍真实执行下游。规范化后语义相同的参数命中同一 key。
     * 非 JSON 输入（解析失败）退回原始字符串，行为与旧版一致。</p>
     */
    private String buildCacheKey(String toolName, String toolInput) {
        try {
            JsonNode node = objectMapper.readTree(toolInput);
            if (node != null && node.isObject()) {
                return toolName + "\n" + canonicalJson(node);
            }
        } catch (Exception ignored) {
            // 非 JSON 输入退回原始字符串拼接
        }
        return toolName + "\n" + toolInput;
    }

    /** 递归规范化 JSON 树：对象键按字典序排序，数组保持原序（顺序本身是语义）。 */
    private String canonicalJson(JsonNode node) {
        if (node.isObject()) {
            List<String> names = new ArrayList<>();
            node.fieldNames().forEachRemaining(names::add);
            java.util.Collections.sort(names);
            StringBuilder sb = new StringBuilder("{");
            for (int i = 0; i < names.size(); i++) {
                if (i > 0) {
                    sb.append(',');
                }
                String name = names.get(i);
                sb.append(name).append(':').append(canonicalJson(node.get(name)));
            }
            return sb.append('}').toString();
        }
        if (node.isArray()) {
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < node.size(); i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(canonicalJson(node.get(i)));
            }
            return sb.append(']').toString();
        }
        return node.toString();
    }

    private void emitEvent(String toolName, String status, String args, String result) {
        if (sink == null) {
            return;
        }
        try {
            var event = objectMapper.createObjectNode();
            event.put("tool_name", toolName);
            event.put("status", status);
            // 子 agent 的工具调用带 agent_id：前端据此把工具事件归到对应子 agent 卡片
            if (agentId != null) {
                event.put("agent_id", agentId);
            }
            if (args != null) event.put("args", args);
            if (result != null) event.put("result", result);
            String json = objectMapper.writeValueAsString(event);
            sink.tryEmitNext("tool_call:" + json);
        } catch (Exception ignored) {
            // emit 失败不影响主流程
            log.warn("emit tool event failed,不影响主流程", ignored);
        }
    }
}
