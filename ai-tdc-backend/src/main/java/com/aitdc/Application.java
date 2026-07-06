package com.aitdc;

import java.util.Set;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;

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
@MapperScan("com.aitdc.mapper")
public class Application {

    private static final Set<String> CLI_COMMANDS =
        Set.of("chat", "query", "agent", "-h", "--help", "-V", "--version");

    public static void main(String[] args) {
        // 首个参数为已知 CLI 命令时进入 CLI 模式，否则启动 Web 服务器
        if (args.length > 0 && isCliCommand(args[0])) {
            var context = new SpringApplicationBuilder(Application.class)
                .web(WebApplicationType.NONE)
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
}
