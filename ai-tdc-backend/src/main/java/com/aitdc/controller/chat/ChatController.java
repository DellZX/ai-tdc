package com.aitdc.controller.chat;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.model.ChatHistory;
import com.aitdc.service.chat.ChatHistoryService;
import com.aitdc.service.mcp.DynamicToolService;

import reactor.core.publisher.Flux;

/**
 * Chat controller with SSE streaming support and conversation memory.
 *
 * <p>对话历史通过 {@link ChatHistoryService} 持久化到 Redis + MySQL，
 * 每次对话时自动检索最近上下文作为 system prompt 注入。
 *
 * <p>动态工具：每次对话时，根据当前用户权限生成 {@link ToolCallback} 列表，
 * 使 AI 能调用用户有权限访问的 center-data 后端接口。</p>
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@RestController
@RequestMapping("/ai-tdc/chat")
public class ChatController {

    private final ChatClient chatClient;
    private final ChatHistoryService chatHistoryService;
    private final DynamicToolService dynamicToolService;

    public ChatController(ChatClient chatClient,
                          ChatHistoryService chatHistoryService,
                          DynamicToolService dynamicToolService) {
        this.chatClient = chatClient;
        this.chatHistoryService = chatHistoryService;
        this.dynamicToolService = dynamicToolService;
    }

    /**
     * 发送聊天消息，返回 SSE 流式响应。
     * 自动保存对话历史并在后续对话中注入上下文。
     * 根据当前用户权限注入动态工具。
     *
     * @param request 聊天请求（message + conversationId）
     * @return SSE 流式 AI 回复
     */
    @PostMapping(value = "/send", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> send(@RequestBody ChatRequest request) {
        String sessionId = request.conversationId() != null && !request.conversationId().isBlank()
            ? request.conversationId()
            : UUID.randomUUID().toString();

        // 先获取历史上下文（不含当前消息）
        List<ChatHistory> history = chatHistoryService.getHistory(sessionId, 10);
        String context = formatHistory(history);

        // 保存用户消息
        chatHistoryService.saveMessage(sessionId, "user", request.message());

        // 获取当前用户有权限的动态工具
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        List<ToolCallback> dynamicTools = dynamicToolService.getToolCallbacksForUser(authentication);

        // 构建请求
        var promptSpec = chatClient.prompt().user(request.message());
        if (!context.isEmpty()) {
            promptSpec.system("以下是之前的对话历史，请结合上下文回答用户的问题：\n\n" + context);
        }

        // 注入动态工具（在默认工具基础上追加用户专属工具）
        if (!dynamicTools.isEmpty()) {
            promptSpec.tools(dynamicTools.toArray(new ToolCallback[0]));
        }

        // 流式响应 + 收集完整回复
        StringBuilder responseBuilder = new StringBuilder();
        return promptSpec.stream().content()
            .doOnNext(responseBuilder::append)
            .doOnComplete(() -> {
                if (!responseBuilder.isEmpty()) {
                    chatHistoryService.saveMessage(sessionId, "assistant", responseBuilder.toString());
                }
            });
    }

    /**
     * 将对话历史格式化为上下文文本。
     */
    private String formatHistory(List<ChatHistory> history) {
        if (history == null || history.isEmpty()) {
            return "";
        }
        return history.stream()
            .map(h -> {
                String role = "user".equals(h.getRole()) ? "用户" : "助手";
                return role + ": " + h.getContent();
            })
            .collect(Collectors.joining("\n"));
    }
}
