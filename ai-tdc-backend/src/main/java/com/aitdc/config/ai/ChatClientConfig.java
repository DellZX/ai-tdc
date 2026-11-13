package com.aitdc.config.ai;

import io.micrometer.observation.ObservationRegistry;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.model.tool.DefaultToolCallingManager;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.tool.execution.ToolExecutionExceptionProcessor;
import org.springframework.ai.tool.resolution.ToolCallbackResolver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring AI ChatClient configuration.
 * Configures the default ChatClient with a music industry assistant system prompt
 * and registers TDC / Music tools so the AI can automatically call them during chat.
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Configuration
public class ChatClientConfig {

    @Bean
    public ChatClient chatClient(ChatClient.Builder builder) {
        return builder
            .defaultSystem("""
                你是 AI-TDC 智能助手，专注于音乐行业的数据分析与洞察。
                你可以帮助用户查询音乐榜单数据、监控曲目表现、分析抖音传播数据、
                管理版权信息、生成 AI 音乐等。请用中文回答用户问题。
                当需要查询实时数据时，你会自动调用可用的工具（Tool）来获取信息。
                """)
            .build();
    }

    /**
     * 工具名容错的 ToolCallingManager（主/备用模型共用）。
     *
     * <p>声明此 bean 后自动装配的默认 ToolCallingManager（@ConditionalOnMissingBean）会退避，
     * 主模型 OpenAiChatModel 自动用它；备用模型在 FallbackChatClientConfig 中显式注入。
     * 装饰逻辑见 {@link ToolNameTolerantToolCallingManager}：
     * 模型把工具名写成 snake_case 等变体时归一化改写，避免整轮流因 No ToolCallback found 崩溃。</p>
     */
    @Bean
    public ToolCallingManager toolCallingManager(
            ToolCallbackResolver toolCallbackResolver,
            ToolExecutionExceptionProcessor toolExecutionExceptionProcessor,
            ObjectProvider<ObservationRegistry> observationRegistry) {
        DefaultToolCallingManager delegate = DefaultToolCallingManager.builder()
            .toolCallbackResolver(toolCallbackResolver)
            .toolExecutionExceptionProcessor(toolExecutionExceptionProcessor)
            .observationRegistry(observationRegistry.getIfAvailable(() -> ObservationRegistry.NOOP))
            // Spring AI 2.0.1 内置工具调用限额默认 per-tool 40 次/单轮总 150 次：实测看板搭建类
            // 复杂任务（查多表结构+多次试数）queryDb 会撞 40 上限被截断，任务未完成（2026-11-13）。
            // 声明本 bean 后 spring.ai.tools.limits yml 配置不生效（自动配置退避），必须在 builder 显式放宽
            .maxCallsPerTool(60)
            .maxCallsPerTool("queryDb", 100)
            .maxTotalToolCalls(250)
            .build();
        return new ToolNameTolerantToolCallingManager(delegate);
    }
}
