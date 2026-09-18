package com.aitdc.runtime.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import com.aitdc.config.ToolExecutionProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import reactor.core.publisher.Sinks;

/**
 * 子 agent 编排工具（agent-as-tool 模式）：主 agent 的工具列表中的一个可调用工具。
 *
 * <p>设计要点：
 * <ul>
 *   <li><b>决策权在模型</b>：是否派生、派几个完全由主 agent 自主判断——任务可拆成
 *       多个独立信息收集分支时才调用本工具，简单问题直接自己查；</li>
 *   <li><b>结构化子任务契约</b>：每个子任务必须带自包含的 objective（含时间范围/平台/口径），
 *       因为子 agent 看不到主对话上下文；</li>
 *   <li><b>并行执行 + 压缩摘要</b>：子任务在独立线程并行跑完整的多轮工具循环，
 *       每个只回传 ≤2000 字符的压缩摘要，不把全量中间结果灌进主 agent 上下文；</li>
 *   <li><b>终答权在主 agent</b>：子 agent 结果只是"参考资料"，主 agent 交叉校验后汇总作答；</li>
 *   <li><b>错误隔离</b>：单个子 agent 失败/被终止返回结构化错误，不炸整轮流，
 *       主 agent 自行决定重试、跳过或基于已有信息作答。</li>
 * </ul>
 *
 * <p>实现 {@link LongRunningTool}：内部要等所有子 agent 跑完各自的工具循环，
 * 使用 subagent-timeout-ms（默认 10 分钟）作为超时，且跳过普通工具的并发限流。</p>
 *
 * @author ai-tdc
 * @date 2026-09-18
 */
public class SubagentDispatchTool implements ToolCallback, LongRunningTool {

    private static final Logger log = LoggerFactory.getLogger(SubagentDispatchTool.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 子 agent 回传给主 agent 的摘要最大字符数，控制主 agent 上下文开销 */
    private static final int SUMMARY_MAX_CHARS = 2000;

    /** 子 agent 系统提示词：职责单一、目标收敛、输出压缩摘要 */
    private static final String SUBAGENT_SYSTEM_PROMPT =
        "你是主智能体派生的并行调研子任务执行器。职责与要求：\n"
            + "1. 只完成分配给你的子任务目标，禁止偏离目标或扩展无关内容；\n"
            + "2. 主动调用可用工具（数据接口/联网搜索/数据库直查）获取真实数据，不要凭记忆编造；\n"
            + "3. 工具调用次数有限，优先做最关键的查询，逐步收敛；\n"
            + "4. 最终输出一段压缩摘要（不超过 2000 字）：核心结论 + 关键数据（标注来源：表名/平台/时间口径）"
            + "+ 如有未查清的点列出 1-2 条；\n"
            + "5. 全程简体中文，不要寒暄，不要反问用户，不要输出 Markdown 标题层级。\n";

    /** 子 agent 线程编号：线程命名用 */
    private static final AtomicInteger WORKER_SEQ = new AtomicInteger(0);

    /**
     * 子 agent 专用线程池：静态共享（每个子 agent 是一次阻塞式模型调用循环），
     * 线程命名便于排查；队列有界，打满时降级由调用线程兜底执行，不丢任务。
     */
    private static final ThreadPoolExecutor EXECUTOR = new ThreadPoolExecutor(
        4, 8, 60L, TimeUnit.SECONDS,
        new LinkedBlockingQueue<>(32),
        runnable -> {
            // 命名线程便于线程 dump 排查；守护线程不阻塞 JVM 退出
            Thread thread = new Thread(runnable, "subagent-worker-" + WORKER_SEQ.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });

    /**
     * 子 agent 工具包装器工厂：由 {@link ChatRuntimeExecutor} 提供，
     * 让子 agent 的工具与主 agent 共用同一套依赖（事件管道/日志/限流），
     * 但携带独立 agentId 与独立调用上限。
     */
    @FunctionalInterface
    public interface SubagentToolWrapperFactory {
        ToolCallback wrap(ToolCallback delegate, String agentId, AtomicInteger callCounter);
    }

    /** 单个子任务：模型给的名字 + 自包含目标 + 本次分配的 agentId */
    private record SubagentTask(String agentId, String agentName, String objective) {}

    private final ChatClient chatClient;
    private final ToolExecutionProperties toolProperties;
    private final SubagentControlService subagentControlService;
    /** 子 agent 可用的原始工具集合（按当前用户权限与预设解析，与主 agent 同源） */
    private final List<ToolCallback> rawTools;
    private final SubagentToolWrapperFactory wrapperFactory;
    private final String sessionId;
    private final String turnId;
    /** 主轮 SSE 管道：子 agent 生命周期事件与主轮事件共用一条流 */
    private final Sinks.Many<String> sink;

    public SubagentDispatchTool(ChatClient chatClient,
                                ToolExecutionProperties toolProperties,
                                SubagentControlService subagentControlService,
                                List<ToolCallback> rawTools,
                                SubagentToolWrapperFactory wrapperFactory,
                                String sessionId,
                                String turnId,
                                Sinks.Many<String> sink) {
        this.chatClient = chatClient;
        this.toolProperties = toolProperties;
        this.subagentControlService = subagentControlService;
        this.rawTools = rawTools;
        this.wrapperFactory = wrapperFactory;
        this.sessionId = sessionId;
        this.turnId = turnId;
        this.sink = sink;
    }

    @Override
    public ToolDefinition getToolDefinition() {
        return new ToolDefinition() {
            @Override
            public String name() {
                return "dispatch_research_subagent";
            }

            @Override
            public String description() {
                return "把复杂任务拆成多个独立子任务并行派发。使用判断标准（自主决定）："
                    + "任务能拆成 2 个以上互不依赖的信息收集分支（如：同时调研多个平台/多个歌手/多个榜单、"
                    + "联网背景调查与内部数据查询并行）时才使用；简单问题、单线查询直接自己调工具，禁止使用本工具。"
                    + "每个子任务的 objective 必须自包含（写清查什么、时间范围、平台、口径），"
                    + "子 agent 看不到我们的对话上下文。各子 agent 并行执行，"
                    + "返回各自 ≤2000 字的压缩摘要，你负责交叉校验后汇总作答。";
            }

            @Override
            public String inputSchema() {
                ObjectNode schema = MAPPER.createObjectNode();
                schema.put("type", "object");
                schema.put("additionalProperties", false);

                ObjectNode properties = MAPPER.createObjectNode();

                ObjectNode subtasks = MAPPER.createObjectNode();
                subtasks.put("type", "array");
                subtasks.put("description", "子任务列表，1-" + toolProperties.getMaxSubagentsPerTurn() + " 个");
                ObjectNode items = MAPPER.createObjectNode();
                items.put("type", "object");
                items.put("additionalProperties", false);
                ObjectNode itemProps = MAPPER.createObjectNode();

                ObjectNode agentName = MAPPER.createObjectNode();
                agentName.put("type", "string");
                agentName.put("description", "子任务短名（2-10 字，如：网易云播放调研）");
                itemProps.set("agent_name", agentName);

                ObjectNode objective = MAPPER.createObjectNode();
                objective.put("type", "string");
                objective.put("description", "子任务目标，必须自包含：查什么对象+什么指标+什么时间范围+什么平台/口径");
                itemProps.set("objective", objective);

                items.set("properties", itemProps);
                ArrayNode requiredItem = MAPPER.createArrayNode();
                requiredItem.add("agent_name");
                requiredItem.add("objective");
                items.set("required", requiredItem);

                subtasks.set("items", items);
                properties.set("subtasks", subtasks);
                schema.set("properties", properties);

                ArrayNode required = MAPPER.createArrayNode();
                required.add("subtasks");
                schema.set("required", required);

                return schema.toString();
            }
        };
    }

    @Override
    public long toolTimeoutMs() {
        // 编排工具整体超时：等所有并行子 agent 跑完（含各自的模型多轮循环）
        return toolProperties.getSubagentTimeoutMs();
    }

    @Override
    public String call(String toolInput) {
        try {
            JsonNode input = MAPPER.readTree(toolInput);
            List<JsonNode> subtaskNodes = new ArrayList<>();
            input.path("subtasks").forEach(subtaskNodes::add);
            if (subtaskNodes.isEmpty()) {
                return buildErrorJson("empty_subtasks", "subtasks 不能为空，请拆分出至少 1 个子任务");
            }

            int maxAgents = toolProperties.getMaxSubagentsPerTurn();
            // 超上限时截断并提示，引导模型收敛子任务数量
            String capNotice = null;
            if (subtaskNodes.size() > maxAgents) {
                capNotice = "子任务数量超过上限（" + maxAgents + "），仅执行前 " + maxAgents + " 个，"
                    + "请合并相似子任务或基于返回结果自行补齐其余部分";
                subtaskNodes = subtaskNodes.subList(0, maxAgents);
            }

            List<SubagentTask> tasks = new ArrayList<>();
            for (JsonNode node : subtaskNodes) {
                String agentId = "sa-" + UUID.randomUUID().toString().substring(0, 8);
                tasks.add(new SubagentTask(agentId,
                    node.path("agent_name").asText("未命名子任务"),
                    node.path("objective").asText("")));
            }
            return dispatch(tasks, capNotice);
        } catch (Exception e) {
            log.error("Subagent dispatch failed: sessionId={}, turnId={}", sessionId, turnId, e);
            return buildErrorJson("dispatch_error", "子任务派发失败: " + e.getMessage());
        }
    }

    /**
     * 编排主流程：注册 → 并行执行 → 逐个回传结果。
     *
     * <p>单个子 agent 失败不影响其他子任务，错误以结构化条目回传给主 agent 决策。</p>
     */
    private String dispatch(List<SubagentTask> tasks, String capNotice) {
        // 注册到运行控制表：前端可按 agentId 精准停止单个子 agent
        for (SubagentTask task : tasks) {
            subagentControlService.register(sessionId, task.agentId());
            emitAgentEvent("start", task.agentId(), task.agentName(), task.objective(), "running", null);
        }

        List<CompletableFuture<ObjectNode>> futures = new ArrayList<>();
        for (SubagentTask task : tasks) {
            futures.add(CompletableFuture.supplyAsync(() -> runSubagent(task), EXECUTOR));
        }

        // 等待全部完成（整体超时由外层 LongRunningTool 机制兜底）
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();

        ArrayNode results = MAPPER.createArrayNode();
        for (int i = 0; i < tasks.size(); i++) {
            SubagentTask task = tasks.get(i);
            ObjectNode result;
            try {
                result = futures.get(i).join();
            } catch (Exception e) {
                log.error("Subagent crashed: agentId={}", task.agentId(), e);
                result = buildAgentResult(task.agentId(), task.agentName(), "error",
                    "子任务执行异常: " + e.getMessage());
            }
            emitAgentEvent("finish", task.agentId(), task.agentName(), null,
                result.path("status").asText("error"), result.path("summary").asText(null));
            results.add(result);
        }

        ObjectNode response = MAPPER.createObjectNode();
        response.set("subagent_results", results);
        if (capNotice != null) {
            response.put("notice", capNotice);
        }
        return response.toString();
    }

    /**
     * 运行单个子 agent：独立工具循环 + 独立调用计数 + 停止检查。
     *
     * <p>阻塞式调用（call().content()），在子 agent 专用线程池执行；
     * 结束时无论成败都注销运行控制表。</p>
     */
    private ObjectNode runSubagent(SubagentTask task) {
        // 用户已手动终止该子 agent：直接返回终止态，不再启动模型循环
        if (subagentControlService.isStopped(sessionId, task.agentId())) {
            return buildAgentResult(task.agentId(), task.agentName(), "stopped", "该子任务已被用户手动终止");
        }

        log.info("Subagent started: agentId={}, name={}, sessionId={}", task.agentId(), task.agentName(), sessionId);
        try {
            // 子 agent 独立调用计数：与主 agent 的 maxToolCallsPerTurn 分开治理
            AtomicInteger subCallCounter = new AtomicInteger();
            List<ToolCallback> subTools = new ArrayList<>(rawTools.size());
            for (ToolCallback raw : rawTools) {
                subTools.add(wrapperFactory.wrap(raw, task.agentId(), subCallCounter));
            }

            String content = chatClient.prompt()
                .system(SUBAGENT_SYSTEM_PROMPT)
                .user(task.objective())
                .tools(subTools.toArray())
                .call()
                .content();

            String summary = truncateSummary(content);
            log.info("Subagent finished: agentId={}, summaryLength={}", task.agentId(),
                summary == null ? 0 : summary.length());
            return buildAgentResult(task.agentId(), task.agentName(), "success", summary);
        } catch (Exception e) {
            log.error("Subagent failed: agentId={}", task.agentId(), e);
            return buildAgentResult(task.agentId(), task.agentName(), "error", "子任务执行失败: " + e.getMessage());
        } finally {
            subagentControlService.unregister(sessionId, task.agentId());
        }
    }

    /** 截断子 agent 摘要到上限字符数 */
    private String truncateSummary(String content) {
        if (content == null || content.isBlank()) {
            return "子任务未产出有效内容";
        }
        return content.length() <= SUMMARY_MAX_CHARS ? content : content.substring(0, SUMMARY_MAX_CHARS) + "...";
    }

    private ObjectNode buildAgentResult(String agentId, String agentName, String status, String summary) {
        ObjectNode node = MAPPER.createObjectNode();
        node.put("agent_id", agentId);
        node.put("agent_name", agentName);
        node.put("status", status);
        node.put("summary", summary == null ? "" : summary);
        return node;
    }

    private String buildErrorJson(String errorCode, String errorMessage) {
        ObjectNode node = MAPPER.createObjectNode();
        node.put("error_code", errorCode);
        node.put("error_message", errorMessage);
        return node.toString();
    }

    /**
     * 发送子 agent 生命周期事件（前缀 agent:）。
     *
     * <p>前端按该前缀渲染子 agent 卡片：start 建卡（含 objective），finish 更新状态与摘要。</p>
     */
    private void emitAgentEvent(String event, String agentId, String agentName,
                                String objective, String status, String summary) {
        if (sink == null) {
            return;
        }
        try {
            ObjectNode node = MAPPER.createObjectNode();
            node.put("event", event);
            node.put("agent_id", agentId);
            node.put("agent_name", agentName);
            if (objective != null) {
                node.put("objective", objective);
            }
            node.put("status", status);
            if (summary != null) {
                node.put("summary", summary);
            }
            sink.tryEmitNext("agent:" + MAPPER.writeValueAsString(node));
        } catch (Exception ignored) {
            // 事件发送失败不影响子 agent 执行
        }
    }
}
