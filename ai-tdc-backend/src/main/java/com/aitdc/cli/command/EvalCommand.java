package com.aitdc.cli.command;

import java.nio.file.Path;

import org.springframework.stereotype.Component;

import com.aitdc.eval.EvalService;

import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/**
 * 运行 AI-TDC 基础评测集。
 */
@Command(
    name = "eval",
    description = "Run AI-TDC evaluation suite",
    mixinStandardHelpOptions = true
)
@Component
public class EvalCommand implements Runnable {

    private final EvalService evalService;

    @Option(names = {"-s", "--suite"}, description = "Classpath suite name under evals/, e.g. rag-smoke")
    private String suite;

    @Option(names = {"-f", "--file"}, description = "JSONL suite file path")
    private Path file;

    @Option(names = {"-l", "--limit"}, description = "Run only the first N cases")
    private Integer limit;

    @Option(names = {"--offline"}, description = "Use mockAnswer from suite instead of calling the model")
    private boolean offline;

    public EvalCommand(EvalService evalService) {
        this.evalService = evalService;
    }

    @Override
    public void run() {
        try {
            Path reportPath;
            if (file != null) {
                reportPath = evalService.runSuite(file, limit, offline);
            } else if (suite != null && !suite.isBlank()) {
                reportPath = evalService.runClasspathSuite(normalizeSuiteName(suite), limit, offline);
            } else {
                reportPath = evalService.runDefaultSuite(limit, offline);
            }
            System.out.println("评测完成，报告已生成：");
            System.out.println(reportPath);
        } catch (Exception e) {
            throw new IllegalStateException("运行评测失败: " + e.getMessage(), e);
        }
    }

    private String normalizeSuiteName(String suiteName) {
        String trimmed = suiteName.trim();
        String fileName = trimmed.endsWith(".jsonl") ? trimmed : trimmed + ".jsonl";
        return "evals/" + fileName;
    }
}
