package com.aitdc.config.ai;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.DefaultToolCallingManager;
import org.springframework.ai.model.tool.DefaultToolExecutionResult;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolExecutionResult;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ToolNameTolerantToolCallingManager（工具名容错管理器）单元测试。
 *
 * <p>覆盖修复"模型调用未注册工具导致整轮流崩溃"的四个场景：
 * ① 变体名（snake_case）改写为注册名后照常执行；
 * ② 全部调用均未注册时不执行任何工具，返回错误结果引导模型自我修正；
 * ③ 混合场景下已注册调用照常执行、错误结果并入最后一条 ToolResponseMessage；
 * ④ 名字完全匹配时原样透传。</p>
 *
 * @author ai-tdc
 * @date 2026-10-09
 */
class ToolNameTolerantToolCallingManagerTest {

    /** 构造指定注册名的工具回调（name 与生产一致的 camelCase 命名） */
    private static ToolCallback callback(String name) {
        return new ToolCallback() {
            @Override
            public ToolDefinition getToolDefinition() {
                return ToolDefinition.builder().name(name).description(name).inputSchema("{}").build();
            }

            @Override
            public String call(String toolInput) {
                return "ok";
            }
        };
    }

    /** 构造带单个工具调用的 assistant 输出 */
    private static AssistantMessage toolCallMessage(String id, String name) {
        return AssistantMessage.builder()
            .content("")
            .toolCalls(List.of(new AssistantMessage.ToolCall(id, "function", name, "{}")))
            .build();
    }

    /** 构造单 Generation 的 ChatResponse */
    private static ChatResponse responseWith(AssistantMessage output) {
        return new ChatResponse(List.of(new Generation(output, ChatGenerationMetadata.NULL)),
                ChatResponseMetadata.builder().build());
    }

    /** 构造带注册工具的 Prompt */
    private static Prompt promptWith(List<ToolCallback> callbacks) {
        return new Prompt(List.of(new UserMessage("查一下播放量")),
                ToolCallingChatOptions.builder().toolCallbacks(callbacks).build());
    }

    /** mock delegate：返回带单条工具结果的历史 */
    private static DefaultToolCallingManager delegateReturning(ToolExecutionResult result) {
        DefaultToolCallingManager delegate = mock(DefaultToolCallingManager.class);
        when(delegate.executeToolCalls(any(Prompt.class), any(ChatResponse.class))).thenReturn(result);
        return delegate;
    }

    @Test
    @DisplayName("模型把 searchTables 幻觉成 search_tables：改写为注册名后照常执行")
    void shouldRewriteVariantNameToRegistered() {
        ToolResponseMessage okMessage = ToolResponseMessage.builder()
            .responses(List.of(new ToolResponseMessage.ToolResponse("t1", "searchTables", "result")))
            .build();
        DefaultToolCallingManager delegate = delegateReturning(DefaultToolExecutionResult.builder()
            .conversationHistory(List.of(new UserMessage("查一下播放量"), okMessage))
            .build());
        ToolNameTolerantToolCallingManager manager = new ToolNameTolerantToolCallingManager(delegate);

        ToolExecutionResult result = manager.executeToolCalls(
                promptWith(List.of(callback("searchTables"))),
                responseWith(toolCallMessage("t1", "search_tables")));

        // delegate 收到的响应中工具名已被改写为注册名
        ArgumentCaptor<ChatResponse> captor = ArgumentCaptor.forClass(ChatResponse.class);
        verify(delegate).executeToolCalls(any(Prompt.class), captor.capture());
        assertEquals("searchTables", captor.getValue().getResult().getOutput().getToolCalls().get(0).name());

        // 返回历史与 delegate 结果一致（2 条消息）
        assertEquals(2, result.conversationHistory().size());
    }

    @Test
    @DisplayName("全部调用均未注册（真幻觉）：不执行任何工具，返回错误结果引导自我修正")
    void shouldReturnErrorResultWhenAllToolsUnknown() {
        DefaultToolCallingManager delegate = mock(DefaultToolCallingManager.class);
        ToolNameTolerantToolCallingManager manager = new ToolNameTolerantToolCallingManager(delegate);

        ToolExecutionResult result = manager.executeToolCalls(
                promptWith(List.of(callback("queryDb"))),
                responseWith(toolCallMessage("t1", "search_tables")));

        // 不应执行任何工具（delegate 不被调用）
        verify(delegate, never()).executeToolCalls(any(Prompt.class), any(ChatResponse.class));

        // 历史 = 用户消息 + assistant 原始输出 + 错误 ToolResponseMessage
        List<Message> history = result.conversationHistory();
        assertEquals(3, history.size());
        ToolResponseMessage error = assertInstanceOf(ToolResponseMessage.class, history.get(2));
        assertEquals(1, error.getResponses().size());
        assertEquals("t1", error.getResponses().get(0).id());
        assertEquals("search_tables", error.getResponses().get(0).name());
        assertTrue(error.getResponses().get(0).responseData().contains("不存在或当前模式不可用"));
    }

    @Test
    @DisplayName("混合场景：已注册调用照常执行，错误结果并入最后一条 ToolResponseMessage")
    void shouldExecuteRegisteredAndAppendErrorWhenMixed() {
        AssistantMessage mixed = AssistantMessage.builder()
            .content("")
            .toolCalls(List.of(
                new AssistantMessage.ToolCall("t1", "function", "queryDb", "{}"),
                new AssistantMessage.ToolCall("t2", "function", "search_tables", "{}")))
            .build();
        ToolResponseMessage dbResult = ToolResponseMessage.builder()
            .responses(List.of(new ToolResponseMessage.ToolResponse("t1", "queryDb", "rows")))
            .build();
        DefaultToolCallingManager delegate = delegateReturning(DefaultToolExecutionResult.builder()
            .conversationHistory(List.of(new UserMessage("查一下播放量"), dbResult))
            .build());
        ToolNameTolerantToolCallingManager manager = new ToolNameTolerantToolCallingManager(delegate);

        ToolExecutionResult result = manager.executeToolCalls(
                promptWith(List.of(callback("queryDb"))),
                responseWith(mixed));

        // delegate 只收到已注册的 queryDb 调用
        ArgumentCaptor<ChatResponse> captor = ArgumentCaptor.forClass(ChatResponse.class);
        verify(delegate).executeToolCalls(any(Prompt.class), captor.capture());
        assertEquals(1, captor.getValue().getResult().getOutput().getToolCalls().size());
        assertEquals("queryDb", captor.getValue().getResult().getOutput().getToolCalls().get(0).name());

        // 最终历史最后一条 ToolResponseMessage = delegate 结果 + 错误结果
        ToolResponseMessage last = assertInstanceOf(ToolResponseMessage.class,
                result.conversationHistory().get(result.conversationHistory().size() - 1));
        assertEquals(2, last.getResponses().size());
        assertEquals("rows", last.getResponses().get(0).responseData());
        assertEquals("search_tables", last.getResponses().get(1).name());
        assertTrue(last.getResponses().get(1).responseData().contains("不存在或当前模式不可用"));
    }

    @Test
    @DisplayName("名字完全匹配：原样透传给 delegate，不做改写")
    void shouldPassThroughWhenNameMatches() {
        ToolResponseMessage okMessage = ToolResponseMessage.builder()
            .responses(List.of(new ToolResponseMessage.ToolResponse("t1", "queryDb", "rows")))
            .build();
        DefaultToolCallingManager delegate = delegateReturning(DefaultToolExecutionResult.builder()
            .conversationHistory(List.of(new UserMessage("查一下播放量"), okMessage))
            .build());
        ToolNameTolerantToolCallingManager manager = new ToolNameTolerantToolCallingManager(delegate);

        manager.executeToolCalls(promptWith(List.of(callback("queryDb"))),
                responseWith(toolCallMessage("t1", "queryDb")));

        ArgumentCaptor<ChatResponse> captor = ArgumentCaptor.forClass(ChatResponse.class);
        verify(delegate).executeToolCalls(any(Prompt.class), captor.capture());
        assertEquals("queryDb", captor.getValue().getResult().getOutput().getToolCalls().get(0).name());
    }
}
