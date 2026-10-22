package com.aitdc.config.ai;

import java.time.Duration;

import com.openai.client.OpenAIClient;
import com.openai.client.OpenAIClientAsyncImpl;
import com.openai.core.ClientOptions;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.http.okhttp.SpringAiOpenAiHttpClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 备用对话模型配置（阿里云百炼 qwen3.8-flash）。
 *
 * <p>主模型（deepseek-v4.1-flash）调用失败时自动降级到备用模型 qwen3.8-flash，
 * 两者同走百炼 OpenAI 兼容 API，仅默认模型不同。手动构建独立 client，
 * 与 Spring AI 自动装配的主客户端隔离（独立超时/重试）。</p>
 *
 * <p>注意：Spring AI 的 OpenAiChatModel.Builder 要求同时提供 sync/async 客户端，
 * 否则 build() 会走 OpenAiSetup 从 spring.ai.openai.* 属性重建客户端并校验凭据。
 * 这里以 OpenAIClientAsyncImpl 为主，sync 客户端通过其 sync() 派生，共享同一套配置。</p>
 *
 * @author ai-tdc
 * @date 2026-08-31
 */
@Configuration
public class FallbackChatClientConfig {

    @Bean("fallbackChatClient")
    public ChatClient fallbackChatClient(
            @Value("${fallback.api-key}") String apiKey,
            @Value("${fallback.base-url}") String baseUrl,
            @Value("${fallback.timeout:3600s}") Duration timeout,
            ToolCallingManager toolCallingManager) {
        // openai-java SDK 的 HTTP 层由 Spring AI 提供的 OkHttp 客户端实现
        SpringAiOpenAiHttpClient httpClient = SpringAiOpenAiHttpClient.builder()
                .timeout(timeout)
                .build();

        ClientOptions options = ClientOptions.builder()
                .baseUrl(baseUrl)
                .apiKey(apiKey)
                .timeout(timeout)
                .httpClient(httpClient)
                .build();

        // async 客户端为主，sync 客户端由其派生（共享同一 ClientOptions）
        OpenAIClientAsyncImpl asyncClient = new OpenAIClientAsyncImpl(options);
        OpenAIClient syncClient = asyncClient.sync();

        // 备用模型:qwen3.8-flash(百炼实测可调,与主模型 deepseek-v4.1-flash 不同厂商互为备份)
        // maxTokens 与主模型对齐:不设时百炼默认 4096,长报告会被中途截断(实测 32768 两模型均接受)
        OpenAiChatOptions defaultOptions = OpenAiChatOptions.builder()
                .model("qwen3.8-flash")
                .maxTokens(32768)
                .build();

        OpenAiChatModel chatModel = OpenAiChatModel.builder()
                .openAiClient(syncClient)
                .openAiClientAsync(asyncClient)
                .options(defaultOptions)
                // 与主模型共用工具名容错的 ToolCallingManager（模型把工具名写成 snake_case 时自动归一化）
                .toolCallingManager(toolCallingManager)
                // retryTemplate 不显式指定:builder 默认套用内部重试模板(限流/瞬时错误自动重试),
                // 与主客户端(spring.ai.openai.retry 配置)形成同等韧性
                .build();

        // 系统提示词已在 prepared.messages() 内（SystemMessage），此处无需默认 system
        return ChatClient.builder(chatModel).build();
    }
}
