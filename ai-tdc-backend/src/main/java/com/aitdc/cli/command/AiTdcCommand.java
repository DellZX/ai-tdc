package com.aitdc.cli.command;

import org.springframework.stereotype.Component;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Spec;

/**
 * AI-TDC 命令行工具顶层命令，聚合 {@code chat} 与 {@code query} 子命令。
 *
 * <p>未指定子命令时打印用法帮助。</p>
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Command(
    name = "ai-tdc",
    mixinStandardHelpOptions = true,
    description = "AI-TDC command line tool",
    subcommands = {ChatCommand.class, QueryCommand.class, AgentCommand.class, EvalCommand.class}
)
@Component
public class AiTdcCommand implements Runnable {

    @Spec
    private CommandSpec spec;

    @Override
    public void run() {
        // 未指定子命令时打印用法帮助
        spec.commandLine().usage(System.out);
    }
}
