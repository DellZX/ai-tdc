package com.aitdc.config.ai;

import java.time.Duration;

import com.openai.client.OpenAIClient;
import com.openai.client.OpenAIClientAsyncImpl;
import com.openai.core.ClientOptions;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.http.okhttp.SpringAiOpenAiHttpClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * DeepSeek 备用模型配置。
 *
 * <p>主模型（MiniMax）调用失败时自动降级到 DeepSeek；也用于前端手动选择
 * DeepSeek 模型或开启"深度思考"模式（deepseek-reasoner）。
 * DeepSeek 提供 OpenAI 兼容 API，复用 Spring AI 的 OpenAiChatModel
 * （Spring AI 2.0 底层为 openai-java SDK，手动构建 DeepSeek 专用 client）。</p>
 *
 * <p>注意：Spring AI 2.0 的 OpenAiChatModel.Builder 要求同时提供 sync/async 客户端，
 * 否则 build() 会走 OpenAiSetup 从 spring.ai.openai.* 属性重建客户端并校验凭据。
 * 这里以 OpenAIClientAsyncImpl 为主，sync 客户端通过其 sync() 派生，共享同一套配置。</p>
 *
 * @author ai-tdc
 * @date 2026-08-31
 */
@Configuration
public class DeepSeekClientConfig {

    @Bean("fallbackChatClient")
    public ChatClient fallbackChatClient(
            @Value("${deepseek.api-key}") String apiKey,
            @Value("${deepseek.base-url}") String baseUrl,
            @Value("${deepseek.timeout:3600s}") Duration timeout) {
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

        // DeepSeek 最新模型为 deepseek-v4-flash（V4 全系列）。
        // 旧的 deepseek-chat / deepseek-reasoner 已于 2026-07-24 官方停用，再调用会直接报错。
        OpenAiChatOptions defaultOptions = OpenAiChatOptions.builder()
                .model("deepseek-v4-flash")
                .build();

        OpenAiChatModel chatModel = OpenAiChatModel.builder()
                .openAiClient(syncClient)
                .openAiClientAsync(asyncClient)
                .options(defaultOptions)
                .build();

        // 系统提示词已在 prepared.messages() 内（SystemMessage），此处无需默认 system
        return ChatClient.builder(chatModel).build();
    }
}
