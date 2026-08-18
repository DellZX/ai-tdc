package com.aitdc.eval;

import java.io.IOException;
import java.io.InputStream;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import com.aitdc.rag.RagRetrievalChunk;
import com.aitdc.rag.RagRetrievalResult;
import com.aitdc.rag.RagService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * RAG 检索评测服务。
 *
 * <p>定位与 {@link EvalService} 互补：EvalService 跑端到端 LLM + 关键词覆盖率，
 * RagEvalService 只跑检索层（直接调 {@link RagService#retrieve}），不调 LLM，
 * 用于排查"召回没命中"导致的下游答非所问问题。</p>
 *
 * <p>指标输出：</p>
 * <ul>
 *   <li>Recall@K：期望命中的文件被召回了多少</li>
 *   <li>HitRate：是否命中至少 1 条</li>
 *   <li>MRR：首个相关结果的排名倒数</li>
 *   <li>Precision@K：召回结果中相关比例</li>
 * </ul>
 *
 * <p>离线模式（ai.tdc.eval.offline=true）下 RagService 不会被装配，
 * 此时本服务的 {@link #runDefaultSuite} 会抛出明确错误，而不是 NPE。</p>
 */
@Service
public class RagEvalService {

    private static final Logger log = LoggerFactory.getLogger(RagEvalService.class);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
        .findAndRegisterModules()
        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    private static final DateTimeFormatter REPORT_TIME_FORMATTER =
        DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    /** 默认 RAG 召回评测用例集 classpath 路径 */
    public static final String DEFAULT_RAG_SUITE_PATH = "evals/rag-recall.jsonl";
    /** RagService 默认 topK */
    private static final int DEFAULT_TOP_K = 4;

    private final ObjectProvider<RagService> ragServiceProvider;
    private final ObjectProvider<RagEvalReportComparator> comparatorProvider;

    public RagEvalService(ObjectProvider<RagService> ragServiceProvider,
                          ObjectProvider<RagEvalReportComparator> comparatorProvider) {
        this.ragServiceProvider = ragServiceProvider;
        this.comparatorProvider = comparatorProvider;
    }

    /**
     * 运行默认 RAG 用例集（evals/rag-recall.jsonl）。
     */
    public Path runDefaultSuite(Integer limit) throws IOException {
        return runClasspathSuite(DEFAULT_RAG_SUITE_PATH, limit);
    }

    /**
     * 运行 classpath 下的 RAG 用例集。
     */
    public Path runClasspathSuite(String resourcePath, Integer limit) throws IOException {
        ClassPathResource resource = new ClassPathResource(resourcePath);
        List<String> lines;
        try (InputStream inputStream = resource.getInputStream();
             InputStreamReader reader = new InputStreamReader(inputStream, StandardCharsets.UTF_8);
             BufferedReader bufferedReader = new BufferedReader(reader)) {
            lines = bufferedReader.lines().toList();
        }
        return runSuiteLines(Paths.get(resourcePath).getFileName().toString(), lines, limit);
    }

    /**
     * 运行文件系统中的 RAG 用例集。
     */
    public Path runSuite(Path suitePath, Integer limit) throws IOException {
        List<String> lines = Files.readAllLines(suitePath, StandardCharsets.UTF_8);
        return runSuiteLines(suitePath.getFileName().toString(), lines, limit);
    }

    private Path runSuiteLines(String suiteName, List<String> lines, Integer limit) throws IOException {
        List<RagEvalCase> cases = loadCases(lines, limit);
        List<RagEvalCaseResult> results = new ArrayList<>();
        for (RagEvalCase evalCase : cases) {
            results.add(runCase(evalCase));
        }
        RagEvalReport report = buildReport(suiteName, results);
        return writeReport(report);
    }

    private List<RagEvalCase> loadCases(List<String> lines, Integer limit) throws IOException {
        List<RagEvalCase> cases = new ArrayList<>();
        for (String line : lines) {
            if (line == null || line.isBlank()) {
                continue;
            }
            cases.add(OBJECT_MAPPER.readValue(line, RagEvalCase.class));
            if (limit != null && limit > 0 && cases.size() >= limit) {
                break;
            }
        }
        return cases;
    }

    private RagEvalCaseResult runCase(RagEvalCase evalCase) {
        RagService ragService = ragServiceProvider.getIfAvailable();
        if (ragService == null) {
            // 离线模式下 RagService 未装配，直接返回失败结果，避免 NPE
            return new RagEvalCaseResult(
                evalCase.id(),
                evalCase.query(),
                List.of(),
                evalCase.expectedFileNames() == null ? List.of() : evalCase.expectedFileNames(),
                0D, 0D, 0D, 0D, 0L,
                "RagService unavailable in offline mode"
            );
        }

        int topK = evalCase.topK() != null && evalCase.topK() > 0 ? evalCase.topK() : DEFAULT_TOP_K;
        long startedAt = System.currentTimeMillis();
        try {
            RagRetrievalResult retrievalResult = ragService.retrieve(evalCase.query(), topK, evalCase.kbIds());
            long latencyMs = System.currentTimeMillis() - startedAt;
            if (retrievalResult.getErrorMessage() != null) {
                return buildErrorResult(evalCase, retrievalResult.getErrorMessage(), latencyMs);
            }
            // 把 chunks 中的文件名按距离升序去重，保持首次出现的位置用于 MRR 计算
            List<String> retrievedFileNames = extractRetrievedFileNames(retrievalResult);
            List<String> expected = evalCase.expectedFileNames() == null ? List.of() : evalCase.expectedFileNames();
            return new RagEvalCaseResult(
                evalCase.id(),
                evalCase.query(),
                retrievedFileNames,
                expected,
                RagEvalMetrics.recallAtK(retrievedFileNames, expected),
                RagEvalMetrics.precisionAtK(retrievedFileNames, expected),
                RagEvalMetrics.hitRate(retrievedFileNames, expected),
                RagEvalMetrics.mrr(retrievedFileNames, expected),
                latencyMs,
                null
            );
        } catch (Exception e) {
            long latencyMs = System.currentTimeMillis() - startedAt;
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            log.warn("[RagEval] 用例 {} 执行失败: {}", evalCase.id(), msg, e);
            return buildErrorResult(evalCase, msg, latencyMs);
        }
    }

    /**
     * 从检索结果中按距离升序提取去重后的文件名列表。
     *
     * <p>RagRetrievalChunk 已按距离升序返回，这里只需按首次出现去重，
     * 同一文件多个 chunk 命中时只保留最靠前的位置。</p>
     */
    private List<String> extractRetrievedFileNames(RagRetrievalResult retrievalResult) {
        List<RagRetrievalChunk> chunks = retrievalResult.getChunks();
        if (chunks == null || chunks.isEmpty()) {
            return List.of();
        }
        // 用 LinkedHashSet 保留首次出现顺序
        Set<String> seen = new LinkedHashSet<>();
        for (RagRetrievalChunk chunk : chunks) {
            String fileName = chunk.getFileName();
            if (fileName != null && !fileName.isBlank()) {
                seen.add(fileName);
            }
        }
        return new ArrayList<>(seen);
    }

    private RagEvalCaseResult buildErrorResult(RagEvalCase evalCase, String errorMessage, long latencyMs) {
        return new RagEvalCaseResult(
            evalCase.id(),
            evalCase.query(),
            List.of(),
            evalCase.expectedFileNames() == null ? List.of() : evalCase.expectedFileNames(),
            0D, 0D, 0D, 0D, latencyMs, errorMessage
        );
    }

    private RagEvalReport buildReport(String suiteName, List<RagEvalCaseResult> results) {
        int totalCases = results.size();
        double avgRecall = results.stream().mapToDouble(RagEvalCaseResult::recallAtK).average().orElse(0D);
        double avgHitRate = results.stream().mapToDouble(RagEvalCaseResult::hitRate).average().orElse(0D);
        double avgMrr = results.stream().mapToDouble(RagEvalCaseResult::mrr).average().orElse(0D);
        double avgLatency = results.stream().mapToLong(RagEvalCaseResult::latencyMs).average().orElse(0D);
        return new RagEvalReport(
            suiteName,
            LocalDateTime.now(),
            totalCases,
            round4(avgRecall),
            round4(avgHitRate),
            round4(avgMrr),
            round4(avgLatency),
            results
        );
    }

    private static double round4(double v) {
        return Math.round(v * 10000D) / 10000D;
    }

    private Path writeReport(RagEvalReport report) throws IOException {
        Path reportDir = Paths.get("evals", "reports");
        Files.createDirectories(reportDir);
        String suiteBase = sanitizeSuiteName(report.suiteName());
        Path reportPath = reportDir.resolve(
            suiteBase + "-" + LocalDateTime.now().format(REPORT_TIME_FORMATTER) + ".json"
        );
        Files.writeString(
            reportPath,
            OBJECT_MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(report),
            StandardCharsets.UTF_8
        );
        return reportPath.toAbsolutePath();
    }

    /**
     * 把本次报告复制为 RAG 基线，存到 {@code evals/baselines/<suite>-baseline.json}。
     *
     * <p>基线文件名固定（不带时间戳），每次保存会覆盖旧基线。
     * 后续 PR 跑 eval 时可用 {@code --baseline <path>} 触发对比。</p>
     */
    public Path saveBaseline(Path reportPath) throws IOException {
        Path baselineDir = Paths.get("evals", "baselines");
        Files.createDirectories(baselineDir);
        String baseName = reportPath.getFileName().toString();
        // 提取 suite 名（去掉时间戳后缀）：rag-recall-20260817-173859.json -> rag-recall
        int dashIdx = baseName.lastIndexOf('-');
        if (dashIdx > 0) {
            String beforeDash = baseName.substring(0, dashIdx);
            int secondDash = beforeDash.lastIndexOf('-');
            if (secondDash > 0) {
                baseName = beforeDash.substring(0, secondDash);
            }
        }
        int dotIdx = baseName.lastIndexOf('.');
        if (dotIdx > 0) {
            baseName = baseName.substring(0, dotIdx);
        }
        Path baselinePath = baselineDir.resolve(baseName + "-baseline.json");
        Files.copy(reportPath, baselinePath, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return baselinePath.toAbsolutePath();
    }

    /**
     * 对比两份 RAG 报告，输出对比结果 JSON 文件。
     */
    public Path compareReports(Path baselinePath, Path currentPath) throws IOException {
        RagEvalReportComparator comparator = comparatorProvider.getIfAvailable();
        if (comparator == null) {
            throw new IllegalStateException("RagEvalReportComparator 未装配，无法对比报告");
        }
        RagEvalCompareResult result = comparator.compare(baselinePath, currentPath);
        return comparator.writeCompareReport(result, baselinePath);
    }

    private String sanitizeSuiteName(String suiteName) {
        String normalized = suiteName == null ? "rag-eval-report" : suiteName;
        int extIndex = normalized.lastIndexOf('.');
        if (extIndex > 0) {
            normalized = normalized.substring(0, extIndex);
        }
        return normalized.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9-_]+", "-");
    }
}
