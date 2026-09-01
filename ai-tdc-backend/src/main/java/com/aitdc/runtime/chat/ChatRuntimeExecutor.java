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
import org.springframework.stereotype.Service;

import com.aitdc.config.ToolExecutionProperties;
import com.aitdc.runtime.chat.ToolCallbackEventWrapper;
import com.aitdc.model.ChatHistory;
import com.aitdc.model.ToolCallRecord;
import com.aitdc.service.chat.SessionEventService;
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

    public ChatRuntimeExecutor(ChatClient chatClient,
                               ChatSystemPromptService chatSystemPromptService,
                               ChatToolRegistry chatToolRegistry,
                               SessionEventService sessionEventService,
                               McpToolLogService mcpToolLogService,
                               ToolExecutionProperties toolProperties,
                               ToolConcurrencyLimiter toolConcurrencyLimiter) {
        this.chatClient = chatClient;
        this.chatSystemPromptService = chatSystemPromptService;
        this.chatToolRegistry = chatToolRegistry;
        this.sessionEventService = sessionEventService;
        this.mcpToolLogService = mcpToolLogService;
        this.toolProperties = toolProperties;
        this.toolConcurrencyLimiter = toolConcurrencyLimiter;
    }

    public PreparedChatRuntime prepare(ChatExecutionRequest request, Sinks.Many<String> sink) {
        ChatRuntimePreset preset = request.preset() != null ? request.preset() : ChatRuntimePreset.standard();
        List<Message> messages = buildMessages(request.history(), request.historySummary(),
            request.message(), request.userId(), preset);
        List<ToolCallbackEventWrapper> wrappedTools = buildWrappedTools(request, preset, sink);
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

    public List<ToolCallRecord> collectToolCallRecords(List<ToolCallbackEventWrapper> wrappers) {
        List<ToolCallRecord> records = new ArrayList<>();
        for (ToolCallbackEventWrapper wrapper : wrappers) {
            records.addAll(wrapper.getToolCallRecords());
        }
        return records;
    }

    public ChatExecutionMetrics buildMetrics(String presetName, long startedAt, int toolCallCount) {
        return new ChatExecutionMetrics(presetName, System.currentTimeMillis() - startedAt, toolCallCount);
    }

    public String toMetadataJson(ChatExecutionMetrics metrics) {
        try {
            return OBJECT_MAPPER.writeValueAsString(Map.of(
                "preset", metrics.presetName(),
                "latency_ms", metrics.latencyMs(),
                "tool_call_count", metrics.toolCallCount()
            ));
        } catch (Exception ignored) {
            // 序列化 metrics 失败,不影响主流程
            log.warn("serialize metrics json failed,不影响主流程", ignored);
            return null;
        }
    }

    private List<Message> buildMessages(List<ChatHistory> history, String historySummary,
                                        String userMessage, Integer userId, ChatRuntimePreset preset) {
        List<Message> messages = new ArrayList<>();
        messages.add(new SystemMessage(chatSystemPromptService.buildSystemPrompt(userId)));

        // 长会话压缩：摘要作为 SystemMessage 前置（在原始 system prompt 之后、历史之前）
        // 让模型先看到关键事实再处理最近几轮原文，避免历史 token 爆炸
        if (preset.enableHistory() && historySummary != null && !historySummary.isBlank()) {
            messages.add(new SystemMessage("以下是历史对话摘要：\n" + historySummary));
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
                    messages.add(new AssistantMessage(text));
                }
            }
        }
        messages.add(new UserMessage(userMessage));
        return messages;
    }

    private List<ToolCallbackEventWrapper> buildWrappedTools(ChatExecutionRequest request,
                                                             ChatRuntimePreset preset,
                                                             Sinks.Many<String> sink) {
        List<ToolCallbackEventWrapper> wrappedTools = new ArrayList<>();
        for (var callback : chatToolRegistry.resolveTools(request.authentication(), preset)) {
            wrappedTools.add(new ToolCallbackEventWrapper(
                callback,
                sink,
                OBJECT_MAPPER,
                sessionEventService,
                mcpToolLogService,
                toolProperties,
                toolConcurrencyLimiter,
                request.sessionId(),
                request.turnId(),
                request.token(),
                request.userEmail(),
                request.userId()
            ));
        }
        return wrappedTools;
    }
}
