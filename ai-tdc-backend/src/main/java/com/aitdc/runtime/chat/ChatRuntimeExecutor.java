package com.aitdc.runtime.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.stereotype.Service;

import com.aitdc.controller.chat.support.ToolCallbackEventWrapper;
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

    private final ChatClient chatClient;
    private final ChatSystemPromptService chatSystemPromptService;
    private final ChatToolRegistry chatToolRegistry;
    private final SessionEventService sessionEventService;
    private final McpToolLogService mcpToolLogService;

    public ChatRuntimeExecutor(ChatClient chatClient,
                               ChatSystemPromptService chatSystemPromptService,
                               ChatToolRegistry chatToolRegistry,
                               SessionEventService sessionEventService,
                               McpToolLogService mcpToolLogService) {
        this.chatClient = chatClient;
        this.chatSystemPromptService = chatSystemPromptService;
        this.chatToolRegistry = chatToolRegistry;
        this.sessionEventService = sessionEventService;
        this.mcpToolLogService = mcpToolLogService;
    }

    public PreparedChatRuntime prepare(ChatExecutionRequest request, Sinks.Many<String> sink) {
        ChatRuntimePreset preset = ChatRuntimePreset.standard();
        List<Message> messages = buildMessages(request.history(), request.message(), request.userId());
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
            return null;
        }
    }

    private List<Message> buildMessages(List<ChatHistory> history, String userMessage, Integer userId) {
        List<Message> messages = new ArrayList<>();
        messages.add(new SystemMessage(chatSystemPromptService.buildSystemPrompt(userId)));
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
