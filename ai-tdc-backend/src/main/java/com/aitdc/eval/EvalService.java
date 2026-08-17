package com.aitdc.eval;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.BufferedReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.core.io.ClassPathResource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import com.aitdc.runtime.chat.ChatBlockingExecutionResult;
import com.aitdc.runtime.chat.ChatExecutionRequest;
import com.aitdc.runtime.chat.ChatRuntimeExecutor;
import com.aitdc.runtime.chat.ChatUserMessageService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * 最小可用评测服务。
 *
 * <p>当前先支持 JSONL 用例集 + 关键词覆盖率评测，后续再逐步扩展到更细粒度指标。</p>
 */
@Service
public class EvalService {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
        .findAndRegisterModules()
        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    private static final DateTimeFormatter REPORT_TIME_FORMATTER =
        DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final ObjectProvider<ChatRuntimeExecutor> chatRuntimeExecutorProvider;
    private final ObjectProvider<ChatUserMessageService> chatUserMessageServiceProvider;

    public EvalService(ObjectProvider<ChatRuntimeExecutor> chatRuntimeExecutorProvider,
                       ObjectProvider<ChatUserMessageService> chatUserMessageServiceProvider) {
        this.chatRuntimeExecutorProvider = chatRuntimeExecutorProvider;
        this.chatUserMessageServiceProvider = chatUserMessageServiceProvider;
    }

    public Path runDefaultSuite(Integer limit) throws IOException {
        return runDefaultSuite(limit, false);
    }

    public Path runClasspathSuite(String resourcePath, Integer limit) throws IOException {
        return runClasspathSuite(resourcePath, limit, false);
    }

    public Path runSuite(Path suitePath, Integer limit) throws IOException {
        return runSuite(suitePath, limit, false);
    }

    public Path runDefaultSuite(Integer limit, boolean offline) throws IOException {
        return runClasspathSuite("evals/chat-smoke.jsonl", limit, offline);
    }

    public Path runClasspathSuite(String resourcePath, Integer limit, boolean offline) throws IOException {
        return runSuite(loadClasspathSuite(resourcePath), limit, offline);
    }

    public Path runSuite(Path suitePath, Integer limit, boolean offline) throws IOException {
        return runSuite(new EvalSuiteSource(
            suitePath.getFileName().toString(),
            Files.readAllLines(suitePath, StandardCharsets.UTF_8)
        ), limit, offline);
    }

    private Path runSuite(EvalSuiteSource suiteSource, Integer limit, boolean offline) throws IOException {
        List<EvalCase> cases = loadCases(suiteSource.lines(), limit);
        List<EvalCaseResult> results = new ArrayList<>();

        for (EvalCase evalCase : cases) {
            results.add(runCase(evalCase, offline));
        }

        EvalReport report = buildReport(suiteSource.name(), results);
        return writeReport(report);
    }

    private EvalSuiteSource loadClasspathSuite(String resourcePath) throws IOException {
        ClassPathResource resource = new ClassPathResource(resourcePath);
        try (InputStream inputStream = resource.getInputStream();
             InputStreamReader reader = new InputStreamReader(inputStream, StandardCharsets.UTF_8);
             BufferedReader bufferedReader = new BufferedReader(reader)) {
            return new EvalSuiteSource(
                Paths.get(resourcePath).getFileName().toString(),
                bufferedReader.lines().toList()
            );
        }
    }

    private List<EvalCase> loadCases(List<String> lines, Integer limit) throws IOException {
        List<EvalCase> cases = new ArrayList<>();
        for (String line : lines) {
            if (line == null || line.isBlank()) {
                continue;
            }
            cases.add(OBJECT_MAPPER.readValue(line, EvalCase.class));
            if (limit != null && limit > 0 && cases.size() >= limit) {
                break;
            }
        }
        return cases;
    }

    private EvalCaseResult runCase(EvalCase evalCase, boolean offline) {
        long startedAt = System.currentTimeMillis();
        if (offline) {
            return buildOfflineCaseResult(evalCase, System.currentTimeMillis() - startedAt);
        }

        try {
            ChatRuntimeExecutor chatRuntimeExecutor = requireChatRuntimeExecutor();
            ChatUserMessageService chatUserMessageService = requireChatUserMessageService();
            String userMessage = chatUserMessageService.buildUserMessage(evalCase.message(), evalCase.kbIds());
            ChatBlockingExecutionResult executionResult = chatRuntimeExecutor.execute(
                new ChatExecutionRequest(null, null, userMessage, List.of(), null, null, null, null)
            );
            return buildCaseResult(evalCase, executionResult);
        } catch (Exception e) {
            return buildErrorCaseResult(evalCase, e, System.currentTimeMillis() - startedAt);
        }
    }

    private EvalCaseResult buildOfflineCaseResult(EvalCase evalCase, long latencyMs) {
        String mockAnswer = evalCase.mockAnswer();
        if (mockAnswer == null || mockAnswer.isBlank()) {
            return new EvalCaseResult(
                evalCase.id(),
                false,
                0D,
                evalCase.expectedKeywords() == null ? List.of() : evalCase.expectedKeywords(),
                "",
                "mock",
                "Offline mode requires mockAnswer in suite case",
                new com.aitdc.runtime.chat.ChatExecutionMetrics("offline-mock", latencyMs, 0)
            );
        }

        return buildCaseResult(
            evalCase,
            new ChatBlockingExecutionResult(
                mockAnswer,
                List.of(),
                new com.aitdc.runtime.chat.ChatExecutionMetrics("offline-mock", latencyMs, 0)
            ),
            "mock"
        );
    }

    private EvalCaseResult buildCaseResult(EvalCase evalCase, ChatBlockingExecutionResult executionResult) {
        return buildCaseResult(evalCase, executionResult, "runtime");
    }

    private EvalCaseResult buildCaseResult(EvalCase evalCase,
                                           ChatBlockingExecutionResult executionResult,
                                           String responseSource) {
        String answer = executionResult.content() == null ? "" : executionResult.content();
        List<String> missingKeywords = new ArrayList<>();
        List<String> expectedKeywords = evalCase.expectedKeywords() == null ? List.of() : evalCase.expectedKeywords();

        String normalizedAnswer = answer.toLowerCase(Locale.ROOT);
        for (String keyword : expectedKeywords) {
            if (keyword == null || keyword.isBlank()) {
                continue;
            }
            if (!normalizedAnswer.contains(keyword.toLowerCase(Locale.ROOT))) {
                missingKeywords.add(keyword);
            }
        }

        double coverage = expectedKeywords.isEmpty()
            ? 1D
            : (double) (expectedKeywords.size() - missingKeywords.size()) / expectedKeywords.size();
        return new EvalCaseResult(
            evalCase.id(),
            missingKeywords.isEmpty(),
            coverage,
            missingKeywords,
            answer,
            responseSource,
            null,
            executionResult.metrics()
        );
    }

    private EvalCaseResult buildErrorCaseResult(EvalCase evalCase, Exception exception, long latencyMs) {
        String errorMessage = exception.getMessage();
        if (errorMessage == null || errorMessage.isBlank()) {
            errorMessage = exception.getClass().getSimpleName();
        }

        return new EvalCaseResult(
            evalCase.id(),
            false,
            0D,
            evalCase.expectedKeywords() == null ? List.of() : evalCase.expectedKeywords(),
            "",
            "runtime",
            errorMessage,
            new com.aitdc.runtime.chat.ChatExecutionMetrics(null, latencyMs, 0)
        );
    }

    private ChatRuntimeExecutor requireChatRuntimeExecutor() {
        ChatRuntimeExecutor executor = chatRuntimeExecutorProvider.getIfAvailable();
        if (executor == null) {
            throw new IllegalStateException("ChatRuntimeExecutor 不可用，请关闭 offline 模式后重试");
        }
        return executor;
    }

    private ChatUserMessageService requireChatUserMessageService() {
        ChatUserMessageService service = chatUserMessageServiceProvider.getIfAvailable();
        if (service == null) {
            throw new IllegalStateException("ChatUserMessageService 不可用，请关闭 offline 模式后重试");
        }
        return service;
    }

    private EvalReport buildReport(String suiteName, List<EvalCaseResult> results) {
        int totalCases = results.size();
        int passedCases = (int) results.stream().filter(EvalCaseResult::passed).count();
        double averageCoverage = results.stream()
            .mapToDouble(EvalCaseResult::keywordCoverage)
            .average()
            .orElse(0D);
        double averageLatencyMs = results.stream()
            .map(EvalCaseResult::metrics)
            .filter(metrics -> metrics != null)
            .mapToLong(metrics -> metrics.latencyMs())
            .average()
            .orElse(0D);

        return new EvalReport(
            suiteName,
            LocalDateTime.now(),
            totalCases,
            passedCases,
            averageCoverage,
            averageLatencyMs,
            results
        );
    }

    private Path writeReport(EvalReport report) throws IOException {
        Path reportDir = Paths.get("evals", "reports");
        Files.createDirectories(reportDir);
        Path reportPath = reportDir.resolve(
            sanitizeSuiteName(report.suiteName()) + "-" + LocalDateTime.now().format(REPORT_TIME_FORMATTER) + ".json"
        );
        Files.writeString(
            reportPath,
            OBJECT_MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(report),
            StandardCharsets.UTF_8
        );
        return reportPath.toAbsolutePath();
    }

    private String sanitizeSuiteName(String suiteName) {
        String normalized = suiteName == null ? "eval-report" : suiteName;
        int extIndex = normalized.lastIndexOf('.');
        if (extIndex > 0) {
            normalized = normalized.substring(0, extIndex);
        }
        return normalized.replaceAll("[^a-zA-Z0-9-_]+", "-");
    }

    private record EvalSuiteSource(String name, List<String> lines) {
    }
}
