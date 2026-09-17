package com.aitdc.config.ai;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.DefaultToolCallingManager;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.model.tool.ToolExecutionResult;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

/**
 * 工具名容错 ToolCallingManager（装饰 DefaultToolCallingManager）。
 *
 * <p>背景：模型偶尔会把 camelCase 工具名幻觉成 snake_case（如把 {@code searchTables}
 * 写成 {@code search_tables}），DefaultToolCallingManager 按 name 精确匹配找不到回调时
 * 直接抛 {@code IllegalStateException: No ToolCallback found}，导致整轮流失败并触发
 * 备用模型降级，用户看到"请求失败"。</p>
 *
 * <p>方案：执行工具前把响应中的工具调用名做归一化匹配（忽略大小写与 {@code _}/{@code -}
 * 分隔符），命中已注册工具则改写为注册名再交给默认管理器执行；
 * 未命中（真幻觉出的不存在的工具）保持原样，走原有报错路径。</p>
 *
 * @author ai-tdc
 * @date 2026-09-17
 */
public class ToolNameTolerantToolCallingManager implements ToolCallingManager {

    private static final Logger log = LoggerFactory.getLogger(ToolNameTolerantToolCallingManager.class);

    private final DefaultToolCallingManager delegate;

    public ToolNameTolerantToolCallingManager(DefaultToolCallingManager delegate) {
        this.delegate = delegate;
    }

    @Override
    public List<ToolDefinition> resolveToolDefinitions(ToolCallingChatOptions options) {
        return delegate.resolveToolDefinitions(options);
    }

    @Override
    public ToolExecutionResult executeToolCalls(Prompt prompt, ChatResponse chatResponse) {
        return delegate.executeToolCalls(prompt, rewriteToolCallNames(prompt, chatResponse));
    }

    /**
     * 把响应里模型发出的工具名改写为已注册的规范名（camelCase &lt;-&gt; snake_case 容错）。
     * 无可改写项时原样返回，避免多余的对象重建。
     */
    private ChatResponse rewriteToolCallNames(Prompt prompt, ChatResponse response) {
        if (!(prompt.getOptions() instanceof ToolCallingChatOptions options)) {
            return response;
        }

        List<ToolCallback> callbacks = options.getToolCallbacks();
        if (callbacks == null || callbacks.isEmpty()) {
            return response;
        }

        // 注册名索引：归一化 key -> 注册名（putIfAbsent 保证首个注册的同名变体优先）
        Map<String, String> nameIndex = new HashMap<>();
        for (ToolCallback callback : callbacks) {
            String registered = callback.getToolDefinition().name();
            nameIndex.putIfAbsent(normalizeKey(registered), registered);
        }

        boolean changed = false;
        List<Generation> rewritten = new ArrayList<>();
        for (Generation generation : response.getResults()) {
            AssistantMessage output = generation.getOutput();
            if (output == null || !output.hasToolCalls()) {
                rewritten.add(generation);
                continue;
            }

            boolean rewrittenThisGeneration = false;
            List<AssistantMessage.ToolCall> fixedCalls = new ArrayList<>();
            for (AssistantMessage.ToolCall toolCall : output.getToolCalls()) {
                String requested = toolCall.name();
                String actual = requested == null ? null : nameIndex.get(normalizeKey(requested));
                if (actual != null && !actual.equals(requested)) {
                    log.warn("Model requested unknown tool '{}', rewritten to registered tool '{}'",
                        requested, actual);
                    fixedCalls.add(new AssistantMessage.ToolCall(
                        toolCall.id(), toolCall.type(), actual, toolCall.arguments()));
                    rewrittenThisGeneration = true;
                } else {
                    fixedCalls.add(toolCall);
                }
            }

            if (rewrittenThisGeneration) {
                // 重建 Generation：只改 toolCalls 里的名字，其余字段原样保留
                AssistantMessage fixedMessage = AssistantMessage.builder()
                    .content(output.getText())
                    .properties(output.getMetadata())
                    .toolCalls(fixedCalls)
                    .media(output.getMedia())
                    .build();
                rewritten.add(new Generation(fixedMessage, generation.getMetadata()));
                changed = true;
            } else {
                rewritten.add(generation);
            }
        }

        return changed ? new ChatResponse(rewritten, response.getMetadata()) : response;
    }

    /**
     * 归一化：小写并去掉 {@code _}/{@code -} 分隔符，使 search_tables / searchTables / SEARCH-TABLES 等价。
     */
    private static String normalizeKey(String name) {
        return name == null ? "" : name.toLowerCase().replaceAll("[_-]", "");
    }
}
