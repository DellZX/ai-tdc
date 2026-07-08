package com.aitdc.config.ai;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.aitdc.mcp.tool.MusicTools;
import com.aitdc.mcp.tool.TdcTools;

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
    public ChatClient chatClient(ChatClient.Builder builder, TdcTools tdcTools, MusicTools musicTools) {
        return builder
            .defaultSystem("""
                你是 AI-TDC 智能助手，专注于音乐行业的数据分析与洞察。
                你可以帮助用户查询音乐榜单数据、监控曲目表现、分析抖音传播数据、
                管理版权信息、生成 AI 音乐等。请用中文回答用户问题。
                当需要查询实时数据时，你会自动调用可用的工具（Tool）来获取信息。
                """)
            .defaultTools(tdcTools, musicTools)
            .build();
    }
}
