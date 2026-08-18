package com.aitdc.cli.command;

import org.springframework.stereotype.Component;

import picocli.CommandLine.Command;

/**
 * 运行 Agent 工作流。
 *
 * <p>用法示例:
 * <pre>
 * ai-tdc agent run "分析本周热歌榜趋势"
 * ai-tdc agent run "分析抖音音乐传播数据" --type supervisor
 * </pre>
 * 支持两种工作流类型:sequential(顺序,默认)和 supervisor(监督者)。</p>
 *
 * <p>子命令 {@link AgentRunSubCommand} 由 picocli {@code subcommands} 注册,
 * 实例化委托给 SpringBeanFactory 以注入 CompiledGraph。</p>
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Command(
    name = "agent",
    description = "Run agent workflow",
    mixinStandardHelpOptions = true,
    subcommands = {AgentRunSubCommand.class}
)
@Component
public class AgentCommand implements Runnable {

    @Override
    public void run() {
        System.out.println("Usage: ai-tdc agent run <query> [--type=sequential|supervisor]");
    }
}
