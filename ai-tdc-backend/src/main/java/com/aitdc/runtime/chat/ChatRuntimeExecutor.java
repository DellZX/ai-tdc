package com.aitdc.runtime.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.stereotype.Service;

import com.aitdc.config.ToolExecutionProperties;
import com.aitdc.model.ChatAttachment;
import com.aitdc.model.ChatHistory;
import com.aitdc.model.Skill;
import com.aitdc.model.ToolCallRecord;
import com.aitdc.service.SkillService;
import com.aitdc.service.chat.SessionEventService;
import com.aitdc.service.document.ChatAttachmentService;
import com.aitdc.service.mcp.McpToolLogService;
import com.fasterxml.jackson.databind.ObjectMapper;

import reactor.core.publisher.Sinks;

/**
 * 聊天运行时执行器。
 *
 * <p>当前职责先收敛为三件事：装配消息、装配工具、提供阻塞式执行入口。</p>
 */
@Service
public class ChatRuntimeExecutor {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final Logger log = LoggerFactory.getLogger(ChatRuntimeExecutor.class);

    private final ChatClient chatClient;
    private final ChatSystemPromptService chatSystemPromptService;
    private final ChatToolRegistry chatToolRegistry;
    private final SessionEventService sessionEventService;
    private final McpToolLogService mcpToolLogService;
    private final ToolExecutionProperties toolProperties;
    private final ToolConcurrencyLimiter toolConcurrencyLimiter;
    private final SkillService skillService;
    private final SubagentControlService subagentControlService;
    private final ChatAttachmentService chatAttachmentService;

    public ChatRuntimeExecutor(ChatClient chatClient,
                               ChatSystemPromptService chatSystemPromptService,
                               ChatToolRegistry chatToolRegistry,
                               SessionEventService sessionEventService,
                               McpToolLogService mcpToolLogService,
                               ToolExecutionProperties toolProperties,
                               ToolConcurrencyLimiter toolConcurrencyLimiter,
                               SkillService skillService,
                               SubagentControlService subagentControlService,
                               ChatAttachmentService chatAttachmentService) {
        this.chatClient = chatClient;
        this.chatSystemPromptService = chatSystemPromptService;
        this.chatToolRegistry = chatToolRegistry;
        this.sessionEventService = sessionEventService;
        this.mcpToolLogService = mcpToolLogService;
        this.toolProperties = toolProperties;
        this.toolConcurrencyLimiter = toolConcurrencyLimiter;
        this.skillService = skillService;
        this.subagentControlService = subagentControlService;
        this.chatAttachmentService = chatAttachmentService;
    }

    public PreparedChatRuntime prepare(ChatExecutionRequest request, Sinks.Many<String> sink) {
        ChatRuntimePreset preset = request.preset() != null ? request.preset() : ChatRuntimePreset.standard();
        List<Message> messages = buildMessages(request.history(), request.historySummary(),
            request.message(), request.userId(), preset, request.skill(), request.pageRoute(),
            request.sessionId());
        List<ToolCallback> wrappedTools = buildWrappedTools(request, preset, sink);
        return new PreparedChatRuntime(preset, messages, wrappedTools);
    }

    public ChatBlockingExecutionResult execute(ChatExecutionRequest request) {
        long startedAt = System.currentTimeMillis();
        PreparedChatRuntime prepared = prepare(request, null);
        var promptSpec = chatClient.prompt().messages(prepared.messages());
        if (!prepared.wrappedTools().isEmpty()) {
            Object[] toolArguments = prepared.wrappedTools().toArray();
            promptSpec.tools(toolArguments);
        }

        String content = promptSpec.call().content();
        List<ToolCallRecord> records = collectToolCallRecords(prepared.wrappedTools());
        ChatExecutionMetrics metrics = buildMetrics(prepared.preset().name(), startedAt, records.size());
        return new ChatBlockingExecutionResult(content, records, metrics);
    }

    public List<ToolCallRecord> collectToolCallRecords(List<ToolCallback> tools) {
        List<ToolCallRecord> records = new ArrayList<>();
        for (ToolCallback tool : tools) {
            // 只有主 agent 的包装器持有调用记录；子 agent 编排工具自身不产生记录（子 agent 的工具记录在各自 wrapper 内）
            if (tool instanceof ToolCallbackEventWrapper wrapper) {
                records.addAll(wrapper.getToolCallRecords());
            }
        }
        return records;
    }

    public ChatExecutionMetrics buildMetrics(String presetName, long startedAt, int toolCallCount) {
        return new ChatExecutionMetrics(presetName, System.currentTimeMillis() - startedAt, toolCallCount);
    }

    /**
     * 构建含模型调用元信息的 metrics（A 方案）。
     *
     * <p>除耗时/工具数外，附带实际模型名、深度思考开关、finish_reason 与 token 用量，
     * 供排查截断(length)与思考超预算等问题。任一元信息缺失时传 null 即可。</p>
     */
    public ChatExecutionMetrics buildMetrics(String presetName, long startedAt, int toolCallCount,
                                             String model, Boolean thinking,
                                             String finishReason,
                                             Integer promptTokens, Integer completionTokens, Integer totalTokens) {
        return new ChatExecutionMetrics(presetName, System.currentTimeMillis() - startedAt, toolCallCount,
            model, thinking, finishReason, promptTokens, completionTokens, totalTokens);
    }

    public String toMetadataJson(ChatExecutionMetrics metrics) {
        try {
            Map<String, Object> node = new java.util.LinkedHashMap<>();
            node.put("preset", metrics.presetName());
            node.put("latency_ms", metrics.latencyMs());
            node.put("tool_call_count", metrics.toolCallCount());
            node.put("model", metrics.model());
            node.put("thinking_enabled", metrics.thinkingEnabled());
            node.put("finish_reason", metrics.finishReason());
            node.put("prompt_tokens", metrics.promptTokens());
            node.put("completion_tokens", metrics.completionTokens());
            node.put("total_tokens", metrics.totalTokens());
            return OBJECT_MAPPER.writeValueAsString(node);
        } catch (Exception ignored) {
            // 序列化 metrics 失败,不影响主流程
            log.warn("serialize metrics json failed,不影响主流程", ignored);
            return null;
        }
    }

    private List<Message> buildMessages(List<ChatHistory> history, String historySummary,
                                        String userMessage, Integer userId, ChatRuntimePreset preset,
                                        String skill, String pageRoute, String sessionId) {
        List<Message> messages = new ArrayList<>();
        // 传入 preset 与 pageRoute：deep-research 追加研究方法论段；悬浮球路由命中字典时追加页面上下文段
        messages.add(new SystemMessage(chatSystemPromptService.buildSystemPrompt(userId, preset, pageRoute)));

        // 长会话压缩：摘要作为 SystemMessage 前置（在原始 system prompt 之后、历史之前）
        // 让模型先看到关键事实再处理最近几轮原文，避免历史 token 爆炸
        if (preset.enableHistory() && historySummary != null && !historySummary.isBlank()) {
            messages.add(new SystemMessage("以下是历史对话摘要：\n" + historySummary));
        }

        // 本会话已生成附件清单(以 DB 为准):历史压缩摘要可能丢失附件 ID/下载路径,
        // 模型凭印象宣称"已生成附件"却给不出真实附件(2026-10-28 session e5361308 事故),
        // 注入真实清单后模型可直接引用旧附件,或明确知道需要重新生成
        String attachmentSegment = buildAttachmentSegment(sessionId, userId);
        if (attachmentSegment != null) {
            messages.add(new SystemMessage(attachmentSegment));
        }

        // eval-replay 等预设禁用历史，保证同输入同输出
        if (preset.enableHistory() && history != null) {
            for (ChatHistory item : history) {
                if (item.getContent() == null || item.getContent().getText() == null) {
                    continue;
                }
                String text = item.getContent().getText();
                if ("user".equals(item.getRole())) {
                    messages.add(new UserMessage(text));
                } else if ("assistant".equals(item.getRole())) {
                    // 历史消息剥 thinking：模型会把上轮"思考里的执行计划"幻觉成"已执行"
                    // （2026-10-26 事故：历史 thinking 写着"执行 5 个 updateWidget……开始"，
                    // 下轮模型误以为已执行完成，直接输出"已更新/验证通过"的成功汇报）
                    text = stripThinkingFromHistory(text);
                    // 工具真实返回摘要（content.digest，模型专用、前端不渲染）拼回消息尾部：
                    // 让模型看到上轮真实数字，引用历史数据时不编造
                    String digest = item.getContent().getDigest();
                    if (digest != null && !digest.isBlank()) {
                        text = text + "\n\n" + digest;
                    }
                    messages.add(new AssistantMessage(text));
                }
            }
        }

        // 用户 @技能：注入该技能的完整说明，让模型真正按技能执行（仅已安装技能生效）
        String skillContext = buildSkillContext(userId, skill);
        if (skillContext != null) {
            messages.add(new SystemMessage(skillContext));
        }

        messages.add(new UserMessage(userMessage));
        return messages;
    }

    /** 会话附件清单注入上限:防长会话多次导出把系统注撑爆 */
    private static final int ATTACHMENT_SEGMENT_LIMIT = 20;

    /**
     * 构建"本会话已生成附件清单"系统注;会话无附件时返回 null 不注入。
     *
     * <p>查询失败按无附件处理(返回 null),不影响对话主链路。</p>
     */
    private String buildAttachmentSegment(String sessionId, Integer userId) {
        if (sessionId == null || sessionId.isBlank() || userId == null) {
            return null;
        }
        List<ChatAttachment> attachments;
        try {
            attachments = chatAttachmentService.listSessionAttachments(sessionId, userId.longValue(),
                ATTACHMENT_SEGMENT_LIMIT);
        } catch (Exception e) {
            log.warn("query session attachments for prompt failed: sessionId={}, error={}", sessionId, e.getMessage());
            return null;
        }
        if (attachments == null || attachments.isEmpty()) {
            return null;
        }

        StringBuilder segment = new StringBuilder();
        segment.append("【本会话已生成附件清单（最高优先级事实，用户取回文件的唯一凭据）】\n");
        segment.append("引用附件或回应导出诉求时,必须使用以下真实附件(ID 与下载路径禁止改动或编造);")
            .append("若用户要的文件不在清单中,必须先调用生成工具实际生成,严禁凭记忆口头宣称已生成：\n");
        for (ChatAttachment attachment : attachments) {
            segment.append("- ").append(attachment.getFileName())
                .append("(附件ID=").append(attachment.getId())
                .append(",下载路径=/ai-tdc/chat/attachments/").append(attachment.getId()).append("/download)\n");
        }
        return segment.toString();
    }

    /**
     * 历史 assistant 消息剥思考块：模型下轮仍能看到上轮 thinking，会把"思考里的执行计划"
     * 幻觉成"已执行"（2026-10-26 事故根因之一），故历史消息一律剥离 thinking 内容。
     *
     * <p>兼容 &lt;think&gt; 与 &lt;thinking&gt; 两种标签并含未闭合兜底；整块剥空时
     * 替换为明确的"该轮未完成"占位说明，防止模型把"只有思考"的历史轮误读为已完成。</p>
     */
    private static String stripThinkingFromHistory(String text) {
        if (text == null || !text.contains("think")) {
            return text;
        }

        String stripped = text.replaceAll("(?is)<\\s*think(?:ing)?\\s*>.*?<\\s*/\\s*think(?:ing)?\\s*>", "");
        stripped = stripped.replaceAll("(?is)<\\s*think(?:ing)?\\s*>.*", "");

        if (stripped.isBlank()) {
            return "（系统注：你上一轮只有思考过程，未输出回答、也未调用任何工具，该轮任务未完成。）";
        }
        return stripped;
    }

    /**
     * 解析 @技能 上下文：命中已安装技能则返回技能说明，否则返回 null（不注入）。
     */
    private String buildSkillContext(Integer userId, String skill) {
        if (skill == null || skill.isBlank()) {
            return null;
        }
        Skill resolved = skillService.resolveInstalledSkillByName(userId, skill);
        if (resolved == null) {
            return null;
        }

        // 使用统计回流：@技能 命中即计数，供技能市场排序与自省分析
        skillService.recordSkillUse(resolved.getId());

        StringBuilder ctx = new StringBuilder();
        ctx.append("用户显式调用了技能「").append(resolved.getName()).append("」，你必须严格按照该技能（SKILL.md）的能力与步骤来执行当前任务，不再按默认通用流程回答。\n");
        ctx.append("技能能力如下：\n");
        if (resolved.getContent() != null && !resolved.getContent().isBlank()) {
            ctx.append("--- 技能说明开始 ---\n").append(resolved.getContent()).append("\n--- 技能说明结束 ---\n");
        } else if (resolved.getDescription() != null && !resolved.getDescription().isBlank()) {
            ctx.append(resolved.getDescription()).append("\n");
        }
        if (resolved.getExample() != null && !resolved.getExample().isBlank()) {
            ctx.append("技能使用示例：\n").append(resolved.getExample()).append("\n");
        }
        return ctx.toString();
    }

    private List<ToolCallback> buildWrappedTools(ChatExecutionRequest request,
                                                             ChatRuntimePreset preset,
                                                             Sinks.Many<String> sink) {
        List<ToolCallback> wrappedTools = new ArrayList<>();
        // 每轮共享治理上下文：主 agent 计数器 + turn 级同参数结果缓存（主/子 agent 共享缓存）
        java.util.concurrent.atomic.AtomicInteger turnCallCount = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.ConcurrentHashMap<String, String> turnResultCache =
            new java.util.concurrent.ConcurrentHashMap<>();
        ToolCallGovernance governance = new ToolCallGovernance(turnCallCount, turnResultCache);
        List<ToolCallback> resolved = chatToolRegistry.resolveTools(request.authentication(), preset);
        for (var callback : resolved) {
            wrappedTools.add(new ToolCallbackEventWrapper(
                callback,
                sink,
                OBJECT_MAPPER,
                sessionEventService,
                mcpToolLogService,
                toolProperties,
                toolConcurrencyLimiter,
                governance,
                request.sessionId(),
                request.turnId(),
                request.token(),
                request.userEmail(),
                request.userId(),
                request.fabActionKey()
            ));
        }

        // agent-as-tool：子 agent 编排工具挂进主 agent 工具列表，是否派生由模型自主判断。
        // 无可用工具的会话（空工具集）派子 agent 没有意义，不挂载
        if (!resolved.isEmpty()) {
            wrappedTools.add(buildSubagentDispatchTool(request, sink, resolved, turnResultCache));
        }
        return wrappedTools;
    }

    /**
     * 构建子 agent 编排工具：携带本轮的会话/认证上下文与 SSE 管道，
     * 子 agent 的工具与主 agent 同源（主轮已解析的工具集合），但走独立的包装器（agentId + 独立调用上限）。
     */
    private SubagentDispatchTool buildSubagentDispatchTool(ChatExecutionRequest request,
                                                           Sinks.Many<String> sink,
                                                           List<ToolCallback> rawTools,
                                                           java.util.concurrent.ConcurrentHashMap<String, String> turnResultCache) {
        return new SubagentDispatchTool(
            chatClient,
            toolProperties,
            subagentControlService,
            rawTools,
            // 子 agent 工具包装器工厂：与主 agent 共用依赖，但带 agentId（事件归卡）与独立调用上限；
            // 结果缓存沿用 turn 级共享（同参数查询跨子 agent 也命中）
            (delegate, agentId, subCallCounter) -> new ToolCallbackEventWrapper(
                delegate,
                sink,
                OBJECT_MAPPER,
                sessionEventService,
                mcpToolLogService,
                toolProperties,
                toolConcurrencyLimiter,
                subagentControlService,
                new ToolCallGovernance(subCallCounter, turnResultCache),
                agentId,
                toolProperties.getSubagentMaxToolCalls(),
                request.sessionId(),
                request.turnId(),
                request.token(),
                request.userEmail(),
                request.userId(),
                null
            ),
            request.sessionId(),
            request.turnId(),
            sink
        );
    }
}
