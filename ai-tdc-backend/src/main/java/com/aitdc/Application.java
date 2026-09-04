package com.aitdc;

import java.util.Set;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.scheduling.annotation.EnableScheduling;

import picocli.CommandLine;

/**
 * Application entry point for the ai-tdc-backend service.
 *
 * <p>支持双模式：CLI 模式（{@code chat}/{@code query} 等命令）与 Web 服务器模式（默认）。
 * 若首个参数为已知 CLI 命令，则以无 Web 方式启动 Spring 上下文并执行命令后退出；
 * 否则按常规方式启动内嵌 Web 服务器。</p>
 *
 * <p>Integrates Spring Boot 4.0, Spring AI 2.0 (MCP server/client + OpenAI model),
 * LangChain4j, and LangGraph4j for multi-agent orchestration.</p>
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@SpringBootApplication
@EnableScheduling
public class Application {

    private static final Set<String> CLI_COMMANDS =
        Set.of("chat", "query", "agent", "eval", "-h", "--help", "-V", "--version");
    private static final String OFFLINE_EVAL_EXCLUDES = String.join(",",
        "org.springframework.ai.mcp.server.common.autoconfigure.McpServerAutoConfiguration",
        "org.springframework.ai.mcp.server.common.autoconfigure.McpServerStatelessAutoConfiguration",
        "org.springframework.ai.mcp.server.common.autoconfigure.ToolCallbackConverterAutoConfiguration",
        "org.springframework.ai.mcp.server.common.autoconfigure.StatelessToolCallbackConverterAutoConfiguration",
        "org.springframework.ai.mcp.server.common.autoconfigure.annotations.McpServerAnnotationScannerAutoConfiguration",
        "org.springframework.ai.mcp.server.common.autoconfigure.annotations.McpServerSpecificationFactoryAutoConfiguration",
        "org.springframework.ai.mcp.server.common.autoconfigure.annotations.StatelessServerSpecificationFactoryAutoConfiguration",
        "org.springframework.ai.mcp.server.webmvc.autoconfigure.McpServerStreamableHttpWebMvcAutoConfiguration",
        "org.springframework.ai.mcp.server.webmvc.autoconfigure.McpServerSseWebMvcAutoConfiguration",
        "org.springframework.ai.mcp.server.webmvc.autoconfigure.McpServerStatelessWebMvcAutoConfiguration",
        "org.springframework.ai.mcp.client.common.autoconfigure.McpClientAutoConfiguration",
        "org.springframework.ai.mcp.client.common.autoconfigure.McpToolCallbackAutoConfiguration",
        "org.springframework.ai.mcp.client.common.autoconfigure.annotations.McpClientAnnotationScannerAutoConfiguration",
        "org.springframework.ai.mcp.client.httpclient.autoconfigure.SseHttpClientTransportAutoConfiguration",
        "org.springframework.ai.mcp.client.httpclient.autoconfigure.StreamableHttpHttpClientTransportAutoConfiguration"
    );

    public static void main(String[] args) {
        // 首个参数为已知 CLI 命令时进入 CLI 模式，否则启动 Web 服务器
        if (args.length > 0 && isCliCommand(args[0])) {
            var context = new SpringApplicationBuilder(Application.class)
                .web(WebApplicationType.NONE)
                .properties(buildCliProperties(args))
                .headless(false)
                .run(args);
            int exitCode = context.getBean(CommandLine.class).execute(args);
            System.exit(exitCode);
        } else {
            SpringApplication.run(Application.class, args);
        }
    }

    private static boolean isCliCommand(String arg) {
        return CLI_COMMANDS.contains(arg);
    }

    private static boolean isOfflineEval(String[] args) {
        if (args.length == 0 || !"eval".equals(args[0])) {
            return false;
        }
        for (String arg : args) {
            if ("--offline".equals(arg)) {
                return true;
            }
        }
        return false;
    }

    private static Map<String, Object> buildCliProperties(String[] args) {
        boolean offlineEval = isOfflineEval(args);
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("server.port", 0);
        properties.put("spring.main.lazy-initialization", true);
        properties.put("ai.tdc.cli-mode", true);
        properties.put("ai.tdc.eval.offline", offlineEval);
        if (offlineEval) {
            properties.put("spring.autoconfigure.exclude", OFFLINE_EVAL_EXCLUDES);
        }
        return properties;
    }
}
