package com.aitdc.cli.command;

import java.nio.file.Path;

import org.springframework.stereotype.Component;

import com.aitdc.eval.EvalService;
import com.aitdc.eval.RagEvalService;

import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/**
 * 运行 AI-TDC 评测集。
 *
 * <p>支持：
 * <ul>
 *   <li>{@code eval -s golden --offline}：跑黄金用例集（默认 25 条端到端用例）</li>
 *   <li>{@code eval --rag}：跑 RAG 检索评测（默认 rag-recall.jsonl，仅看召回指标）</li>
 *   <li>{@code eval --save-baseline}：把本次结果保存为基线</li>
 *   <li>{@code eval --baseline <path>}：与基线对比，输出回归/改进明细</li>
 * </ul>
 */
@Command(
    name = "eval",
    description = "Run AI-TDC evaluation suite",
    mixinStandardHelpOptions = true
)
@Component
public class EvalCommand implements Runnable {

    private final EvalService evalService;
    private final RagEvalService ragEvalService;

    @Option(names = {"-s", "--suite"}, description = "Classpath suite name under evals/, e.g. golden / rag-smoke")
    private String suite;

    @Option(names = {"-f", "--file"}, description = "JSONL suite file path")
    private Path file;

    @Option(names = {"-l", "--limit"}, description = "Run only the first N cases")
    private Integer limit;

    @Option(names = {"--offline"}, description = "Use mockAnswer from suite instead of calling the model")
    private boolean offline;

    @Option(names = {"--token"}, description = "center-data Bearer token：在线真实链路用例（case 带 preset 时）经 Redis 反查 userId 构造身份，支持动态工具与 exportData 导出链路")
    private String token;

    @Option(names = {"--baseline"}, description = "Baseline report path to compare against")
    private Path baseline;

    @Option(names = {"--save-baseline"}, description = "Save this run as a baseline under evals/baselines/")
    private boolean saveBaseline;

    @Option(names = {"--rag"}, description = "Run RAG retrieval eval (rag-recall.jsonl), only evaluates retrieval layer")
    private boolean rag;

    public EvalCommand(EvalService evalService, RagEvalService ragEvalService) {
        this.evalService = evalService;
        this.ragEvalService = ragEvalService;
    }

    @Override
    public void run() {
        try {
            Path reportPath = runSuite();
            System.out.println("评测完成，报告已生成：");
            System.out.println(reportPath);

            if (rag) {
                // RAG 评测也支持基线保存与对比（基于 Recall@K 差值判定回归）
                if (saveBaseline) {
                    Path baselinePath = ragEvalService.saveBaseline(reportPath);
                    System.out.println("已保存为 RAG 基线：" + baselinePath);
                }
                if (baseline != null) {
                    Path comparePath = ragEvalService.compareReports(baseline, reportPath);
                    System.out.println("RAG 对比报告已生成：" + comparePath);
                }
            } else {
                if (saveBaseline) {
                    Path baselinePath = evalService.saveBaseline(reportPath);
                    System.out.println("已保存为基线：" + baselinePath);
                }
                if (baseline != null) {
                    Path comparePath = evalService.compareReports(baseline, reportPath);
                    System.out.println("对比报告已生成：" + comparePath);
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException("运行评测失败: " + e.getMessage(), e);
        }
    }

    private Path runSuite() throws Exception {
        // --rag 优先：跑 RAG 检索评测
        if (rag) {
            if (file != null) {
                return ragEvalService.runSuite(file, limit);
            }
            if (suite != null && !suite.isBlank()) {
                return ragEvalService.runClasspathSuite(normalizeSuiteName(suite), limit);
            }
            return ragEvalService.runDefaultSuite(limit);
        }
        if (file != null) {
            return evalService.runSuite(file, limit, offline, token);
        }
        if (suite != null && !suite.isBlank()) {
            return evalService.runClasspathSuite(normalizeSuiteName(suite), limit, offline, token);
        }
        return evalService.runDefaultSuite(limit, offline);
    }

    private String normalizeSuiteName(String suiteName) {
        String trimmed = suiteName.trim();
        String fileName = trimmed.endsWith(".jsonl") ? trimmed : trimmed + ".jsonl";
        return "evals/" + fileName;
    }
}
