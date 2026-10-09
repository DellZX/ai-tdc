package com.aitdc.config.ai;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.DefaultToolCallingManager;
import org.springframework.ai.model.tool.DefaultToolExecutionResult;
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
 * 未命中（真幻觉出的不存在的工具）不再走原有抛异常炸流路径，而是剥离该调用并
 * 生成错误结果回给模型，引导其改用 search_tools/call_tool 自我修正，对话不中断。</p>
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
        if (!(prompt.getOptions() instanceof ToolCallingChatOptions options)) {
            return delegate.executeToolCalls(prompt, chatResponse);
        }

        // 注册名索引：归一化 key -> 注册名（putIfAbsent 保证首个注册的同名变体优先）
        List<ToolCallback> callbacks = options.getToolCallbacks();
        Map<String, String> nameIndex = new HashMap<>();
        if (callbacks != null) {
            for (ToolCallback callback : callbacks) {
                String registered = callback.getToolDefinition().name();
                nameIndex.putIfAbsent(normalizeKey(registered), registered);
            }
        }

        // 改写变体名，同时收集真幻觉（注册表里不存在）的调用
        List<AssistantMessage.ToolCall> unmatched = new ArrayList<>();
        ChatResponse normalized = rewriteToolCallNames(chatResponse, nameIndex, unmatched);
        if (unmatched.isEmpty()) {
            return delegate.executeToolCalls(prompt, normalized);
        }

        // 真幻觉不再抛异常炸流：生成错误结果回给模型，引导其改用 search_tools/call_tool 自我修正
        List<String> names = unmatched.stream().map(AssistantMessage.ToolCall::name).toList();
        log.warn("Model requested unregistered tool(s) {}, returning error result to model", names);
        List<ToolResponseMessage.ToolResponse> errorResponses = unmatched.stream()
            .map(call -> new ToolResponseMessage.ToolResponse(call.id(), call.name(),
                "工具 " + call.name() + " 不存在或当前模式不可用，请勿再次调用。"
                    + "如需类似能力，先用 search_tools 检索可用工具，再用 call_tool 调用。"))
            .toList();

        // 未注册调用从响应中剥离，已注册的照常交给 delegate 执行；全部未注册则跳过执行
        ChatResponse stripped = stripToolCalls(normalized, unmatched);
        if (stripped == null) {
            List<org.springframework.ai.chat.messages.Message> history =
                new ArrayList<>(prompt.getInstructions());
            if (chatResponse.getResult() != null && chatResponse.getResult().getOutput() != null) {
                history.add(chatResponse.getResult().getOutput());
            }
            history.add(ToolResponseMessage.builder().responses(errorResponses).build());
            return DefaultToolExecutionResult.builder().conversationHistory(history).build();
        }
        return appendErrorResponses(delegate.executeToolCalls(prompt, stripped), errorResponses);
    }

    /**
     * 把响应里模型发出的工具名改写为已注册的规范名（camelCase &lt;-&gt; snake_case 容错）。
     * 无可改写项时原样返回；注册表里找不到的调用收集进 {@code unmatched}（按 id 记录）。
     */
    private ChatResponse rewriteToolCallNames(ChatResponse response, Map<String, String> nameIndex,
                                              List<AssistantMessage.ToolCall> unmatched) {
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
                if (actual == null) {
                    // 真幻觉：注册表里不存在，记录后原样保留（由调用方统一剥离）
                    unmatched.add(toolCall);
                    fixedCalls.add(toolCall);
                } else if (!actual.equals(requested)) {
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
                rewritten.add(rebuildGeneration(generation, output, fixedCalls));
                changed = true;
            } else {
                rewritten.add(generation);
            }
        }

        return changed ? new ChatResponse(rewritten, response.getMetadata()) : response;
    }

    /** 剥离未注册的工具调用；剥离后没有任何已注册调用时返回 null（表示全部未注册）。 */
    private static ChatResponse stripToolCalls(ChatResponse response, List<AssistantMessage.ToolCall> unmatched) {
        Set<String> unmatchedIds = new HashSet<>();
        for (AssistantMessage.ToolCall call : unmatched) {
            unmatchedIds.add(call.id());
        }

        boolean hasMatched = false;
        List<Generation> stripped = new ArrayList<>();
        for (Generation generation : response.getResults()) {
            AssistantMessage output = generation.getOutput();
            if (output == null || !output.hasToolCalls()) {
                stripped.add(generation);
                continue;
            }

            List<AssistantMessage.ToolCall> kept = output.getToolCalls().stream()
                .filter(call -> !unmatchedIds.contains(call.id()))
                .toList();
            if (!kept.isEmpty()) {
                hasMatched = true;
            }
            stripped.add(rebuildGeneration(generation, output, kept));
        }
        return hasMatched ? new ChatResponse(stripped, response.getMetadata()) : null;
    }

    /** 只替换 toolCalls 重建 Generation，其余字段原样保留。 */
    private static Generation rebuildGeneration(Generation generation, AssistantMessage output,
                                                List<AssistantMessage.ToolCall> toolCalls) {
        AssistantMessage fixedMessage = AssistantMessage.builder()
            .content(output.getText())
            .properties(output.getMetadata())
            .toolCalls(toolCalls)
            .media(output.getMedia())
            .build();
        return new Generation(fixedMessage, generation.getMetadata());
    }

    /** 把未注册工具的错误结果并入 delegate 返回的 ToolResponseMessage，保持 returnDirect 语义不变。 */
    private static ToolExecutionResult appendErrorResponses(ToolExecutionResult result,
                                                            List<ToolResponseMessage.ToolResponse> errorResponses) {
        List<org.springframework.ai.chat.messages.Message> history =
            new ArrayList<>(result.conversationHistory());
        if (!history.isEmpty()
                && history.get(history.size() - 1) instanceof ToolResponseMessage lastMessage) {
            List<ToolResponseMessage.ToolResponse> merged = new ArrayList<>(lastMessage.getResponses());
            merged.addAll(errorResponses);
            history.set(history.size() - 1, ToolResponseMessage.builder().responses(merged).build());
        } else {
            history.add(ToolResponseMessage.builder().responses(errorResponses).build());
        }
        return DefaultToolExecutionResult.builder()
            .conversationHistory(history)
            .returnDirect(result.returnDirect())
            .build();
    }

    /**
     * 归一化：小写并去掉 {@code _}/{@code -} 分隔符，使 search_tables / searchTables / SEARCH-TABLES 等价。
     */
    private static String normalizeKey(String name) {
        return name == null ? "" : name.toLowerCase().replaceAll("[_-]", "");
    }
}
