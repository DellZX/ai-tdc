package com.aitdc.cli.command;

import java.util.HashMap;
import java.util.Map;

import org.bsc.langgraph4j.CompiledGraph;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import com.aitdc.agent.graph.WorkflowState;

import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/**
 * 运行 Agent 工作流。
 *
 * <p>用法示例：
 * <pre>
 * ai-tdc agent run "分析本周热歌榜趋势"
 * ai-tdc agent run "分析抖音音乐传播数据" --type supervisor
 * </pre>
 * 支持两种工作流类型：sequential（顺序，默认）和 supervisor（监督者）。</p>
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Command(
    name = "agent",
    description = "Run agent workflow",
    mixinStandardHelpOptions = true,
    subcommands = {AgentCommand.RunSub.class}
)
@Component
public class AgentCommand implements Runnable {

    @Override
    public void run() {
        System.out.println("Usage: ai-tdc agent run <query> [--type=sequential|supervisor]");
    }

    /**
     * agent run 子命令，执行工作流并输出结果。
     */
    @Command(
        name = "run",
        description = "Run an agent workflow with a user query",
        mixinStandardHelpOptions = true
    )
    @Component
    public static class RunSub implements Runnable {

        private final CompiledGraph<WorkflowState> sequentialWorkflow;
        private final CompiledGraph<WorkflowState> supervisorWorkflow;

        public RunSub(
                @Qualifier("sequentialWorkflow") CompiledGraph<WorkflowState> sequentialWorkflow,
                @Qualifier("supervisorWorkflow") CompiledGraph<WorkflowState> supervisorWorkflow) {
            this.sequentialWorkflow = sequentialWorkflow;
            this.supervisorWorkflow = supervisorWorkflow;
        }

        @Parameters(index = "0", description = "User query for the agent")
        private String query;

        @Option(names = {"-t", "--type"},
            description = "Workflow type: sequential (default) or supervisor",
            defaultValue = "sequential")
        private String workflowType;

        @Override
        public void run() {
            CompiledGraph<WorkflowState> graph =
                "supervisor".equalsIgnoreCase(workflowType)
                    ? supervisorWorkflow : sequentialWorkflow;

            Map<String, Object> inputs = new HashMap<>();
            inputs.put("query", query);

            try {
                var result = graph.invoke(inputs);
                if (result.isPresent()) {
                    WorkflowState state = result.get();
                    System.out.println("=== Agent Workflow Result ===");
                    System.out.println("Query: " + state.query());
                    String analysis = state.analysisResult();
                    if (analysis != null && !analysis.isBlank()) {
                        System.out.println("\n--- Analysis ---");
                        System.out.println(analysis);
                    }
                    String strategy = state.strategyResult();
                    if (strategy != null && !strategy.isBlank()) {
                        System.out.println("\n--- Strategy ---");
                        System.out.println(strategy);
                    }
                } else {
                    System.err.println("Workflow returned no result.");
                }
            } catch (Exception e) {
                System.err.println("Agent workflow failed: " + e.getMessage());
            }
        }
    }
}
