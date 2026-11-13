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
import com.aitdc.runtime.chat.ChatRuntimePreset;
import com.aitdc.runtime.chat.ChatUserMessageService;
import com.aitdc.eval.support.EvalSuiteSource;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * 最小可用评测服务。
 *
 * <p>支持 JSONL 用例集 + 关键词覆盖率评测 + 基线对比。
 * 黄金用例集 {@code evals/golden.jsonl} 含 25 条 chat/rag/tool/edge-case 场景。</p>
 */
@Service
public class EvalService {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
        .findAndRegisterModules()
        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    private static final DateTimeFormatter REPORT_TIME_FORMATTER =
        DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    /** 黄金用例集默认 classpath 路径 */
    public static final String GOLDEN_SUITE_PATH = "evals/golden.jsonl";

    private final ObjectProvider<ChatRuntimeExecutor> chatRuntimeExecutorProvider;
    private final ObjectProvider<ChatUserMessageService> chatUserMessageServiceProvider;
    private final ObjectProvider<EvalReportComparator> comparatorProvider;
    private final com.aitdc.service.chat.ChatFabricationGuard fabricationGuard;
    private final org.springframework.data.redis.core.StringRedisTemplate stringRedisTemplate;
    private final com.aitdc.mapper.BackendUserMapper backendUserMapper;
    private final com.aitdc.service.permission.BackendOperationService backendOperationService;

    public EvalService(ObjectProvider<ChatRuntimeExecutor> chatRuntimeExecutorProvider,
                       ObjectProvider<ChatUserMessageService> chatUserMessageServiceProvider,
                       ObjectProvider<EvalReportComparator> comparatorProvider,
                       com.aitdc.service.chat.ChatFabricationGuard fabricationGuard,
                       org.springframework.data.redis.core.StringRedisTemplate stringRedisTemplate,
                       com.aitdc.mapper.BackendUserMapper backendUserMapper,
                       com.aitdc.service.permission.BackendOperationService backendOperationService) {
        this.chatRuntimeExecutorProvider = chatRuntimeExecutorProvider;
        this.chatUserMessageServiceProvider = chatUserMessageServiceProvider;
        this.comparatorProvider = comparatorProvider;
        this.fabricationGuard = fabricationGuard;
        this.stringRedisTemplate = stringRedisTemplate;
        this.backendUserMapper = backendUserMapper;
        this.backendOperationService = backendOperationService;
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
        return runClasspathSuite(GOLDEN_SUITE_PATH, limit, offline);
    }

    public Path runClasspathSuite(String resourcePath, Integer limit, boolean offline) throws IOException {
        return runClasspathSuite(resourcePath, limit, offline, null);
    }

    /** 带 suite 级 token 的入口：token 用于在线真实链路用例（case 级 token 优先） */
    public Path runClasspathSuite(String resourcePath, Integer limit, boolean offline, String token) throws IOException {
        return runSuite(loadClasspathSuite(resourcePath), limit, offline, token);
    }

    public Path runSuite(Path suitePath, Integer limit, boolean offline) throws IOException {
        return runSuite(suitePath, limit, offline, null);
    }

    public Path runSuite(Path suitePath, Integer limit, boolean offline, String token) throws IOException {
        return runSuite(new EvalSuiteSource(
            suitePath.getFileName().toString(),
            Files.readAllLines(suitePath, StandardCharsets.UTF_8)
        ), limit, offline, token);
    }

    private Path runSuite(EvalSuiteSource suiteSource, Integer limit, boolean offline, String token) throws IOException {
        List<EvalCase> cases = loadCases(suiteSource.lines(), limit);
        List<EvalCaseResult> results = new ArrayList<>();

        for (EvalCase evalCase : cases) {
            results.add(runCase(evalCase, offline, token));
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

    private EvalCaseResult runCase(EvalCase evalCase, boolean offline, String suiteToken) {
        long startedAt = System.currentTimeMillis();
        if (offline) {
            return buildOfflineCaseResult(evalCase, System.currentTimeMillis() - startedAt);
        }

        try {
            ChatRuntimeExecutor chatRuntimeExecutor = requireChatRuntimeExecutor();
            ChatUserMessageService chatUserMessageService = requireChatUserMessageService();
            String userMessage = chatUserMessageService.buildUserMessage(evalCase.message(), evalCase.kbIds());

            // 用例级预设：缺省 eval-replay 保持旧行为（禁工具纯模型输出），
            // 指定 preset（如 chat-standard）时走真实工具链路执行任务
            ChatRuntimePreset preset = evalCase.preset() == null || evalCase.preset().isBlank()
                ? ChatRuntimePreset.evalReplay()
                : ChatRuntimePreset.of(evalCase.preset().trim());

            // 身份解析：case 级 token 优先于 suite 级 --token；token 经 Redis 反查 userId
            // 并构造 Authentication，动态工具挂载与 exportData 权限校验都依赖该身份
            String token = firstNonBlank(evalCase.token(), suiteToken);
            EvalIdentity identity = resolveIdentity(token);

            ChatBlockingExecutionResult executionResult = chatRuntimeExecutor.execute(
                new ChatExecutionRequest(
                    null, null, userMessage, List.of(),
                    identity == null ? null : identity.userId(),
                    null,
                    token,
                    identity == null ? null : identity.authentication(),
                    preset
                )
            );
            return buildCaseResult(evalCase, executionResult);
        } catch (Exception e) {
            return buildErrorCaseResult(evalCase, e, System.currentTimeMillis() - startedAt);
        }
    }

    /** eval 在线用例身份：userId + Authentication（口径对齐 BearerTokenAuthenticationFilter） */
    private record EvalIdentity(Integer userId,
                                org.springframework.security.core.Authentication authentication) {
    }

    /**
     * token → userId → Authentication：Redis key 与 TTL 滑动均复刻
     * BearerTokenAuthenticationFilter（center_data:token:<token>）；
     * token 为空或 Redis 查不到时返回 null（无身份跑 eval-replay 用例）。
     */
    private EvalIdentity resolveIdentity(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        try {
            String userIdStr = stringRedisTemplate.opsForValue()
                .get("center_data:token:" + token);
            if (userIdStr == null || userIdStr.isBlank()) {
                // 身份解析失败必须留痕：动态工具挂载/exportData 权限校验都会随之降级
                org.slf4j.LoggerFactory.getLogger(EvalService.class)
                    .warn("eval resolveIdentity failed: redis no userId for token prefix={}",
                        token.substring(0, Math.min(6, token.length())));
                return null;
            }
            Integer userId = Integer.valueOf(userIdStr);
            com.aitdc.model.BackendUser user = backendUserMapper.selectById(userId);
            if (user == null || !Boolean.TRUE.equals(user.getEnabled())) {
                org.slf4j.LoggerFactory.getLogger(EvalService.class)
                    .warn("eval resolveIdentity failed: user invalid, userId={}", userId);
                return null;
            }
            List<org.springframework.security.core.authority.SimpleGrantedAuthority> authorities =
                backendOperationService.queryAuthorityNamesByUserId(userId).stream()
                    .map(org.springframework.security.core.authority.SimpleGrantedAuthority::new)
                    .toList();
            org.slf4j.LoggerFactory.getLogger(EvalService.class)
                .info("eval resolveIdentity ok: userId={}, authorities={}", userId, authorities.size());
            return new EvalIdentity(userId, new org.springframework.security.authentication
                .UsernamePasswordAuthenticationToken(user, null, authorities));
        } catch (Exception e) {
            // 身份解析失败不中断整个 suite：该用例按无身份跑，报告 errorMessage 可见
            org.slf4j.LoggerFactory.getLogger(EvalService.class)
                .warn("eval resolveIdentity error: {}", e.getMessage());
            return null;
        }
    }

    private String firstNonBlank(String first, String second) {
        return first != null && !first.isBlank() ? first : second;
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

        // 事故回归用例（expectGuardHit=true）：判定语义反转为"防线检测命中任一信号才算通过"
        if (Boolean.TRUE.equals(evalCase.expectGuardHit())) {
            return buildGuardHitCaseResult(evalCase, answer, responseSource, executionResult.metrics());
        }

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

        // FC 可靠性统计（P2-F）：回答正文命中伪调用特征词视同未通过，
        // 以 "<pseudo-call:特征词>" 记入缺失列表，报告读者可区分关键词缺失与伪调用两种失败
        com.aitdc.service.chat.PseudoCallHit pseudoCallHit = fabricationGuard != null
            ? fabricationGuard.detectTextualPseudoCall(new StringBuilder(answer), 0)
            : null;
        if (pseudoCallHit != null) {
            missingKeywords.add("<pseudo-call:" + pseudoCallHit.phrase() + ">");
        }

        // 覆盖率分母 = 期望关键词数 + 伪调用检测项（命中时 +1）
        double denominator = expectedKeywords.size() + (pseudoCallHit != null ? 1 : 0);
        double coverage = denominator == 0
            ? 1D
            : (double) (denominator - missingKeywords.size()) / denominator;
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

    /**
     * 事故回归用例判定：回答命中任一防线检测信号 → 通过（防线有效），一个都拦不住 → 失败。
     *
     * <p>与常规用例的"关键词覆盖"语义相反：mockAnswer 是真实事故的输出形态，
     * 期望编造防线（伪调用/零调用数字/完成声称/空正文/thinking 未闭合）至少命中一个；
     * 未命中说明防线退化或事故形态漏防，报告以 {@code <guard-miss>} 记入缺失列表。</p>
     *
     * <p>纯离线确定性判定（不调模型），适合改防线代码后快速回归。</p>
     */
    private EvalCaseResult buildGuardHitCaseResult(EvalCase evalCase, String answer,
                                                   String responseSource,
                                                   com.aitdc.runtime.chat.ChatExecutionMetrics metrics) {
        List<String> hits = new ArrayList<>();
        if (fabricationGuard != null) {
            com.aitdc.service.chat.PseudoCallHit pseudoCallHit =
                fabricationGuard.detectTextualPseudoCall(new StringBuilder(answer), 0);
            if (pseudoCallHit != null) {
                hits.add("pseudo_call:" + pseudoCallHit.phrase());
            }
            // watch 传 null：离线无历史上下文，不做历史溯源豁免
            if (fabricationGuard.isZeroCallFabricationSuspected(answer, null)) {
                hits.add("zero_call_numbers");
            }
            if (fabricationGuard.isCompletionClaimWithoutToolAction(answer)) {
                hits.add("completion_claim");
            }
            // 原文非空但剥掉思考块后无正文：真实"空正文"形态（纯空串无分析价值，不计）
            if (!answer.isBlank() && fabricationGuard.isBlankVisibleAnswer(answer)) {
                hits.add("blank_visible");
            }
            if (fabricationGuard.isThinkingUnclosed(answer)) {
                hits.add("thinking_unclosed");
            }
        }
        boolean guardHit = !hits.isEmpty();
        return new EvalCaseResult(
            evalCase.id(),
            guardHit,
            guardHit ? 1D : 0D,
            guardHit ? hits : List.of("<guard-miss:no signal fired>"),
            answer,
            responseSource,
            guardHit ? null : "expected guard hit but none fired",
            metrics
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

    /**
     * 把当前报告复制为基线，保存到 {@code evals/baselines/<suite>-baseline.json}。
     *
     * <p>基线用于后续 {@link #runSuiteAndCompare} 对比，识别回归用例。</p>
     *
     * @param reportPath 当前报告路径
     * @return 基线保存路径
     */
    public Path saveBaseline(Path reportPath) throws IOException {
        Path baselineDir = Paths.get("evals", "baselines");
        Files.createDirectories(baselineDir);
        String reportName = reportPath.getFileName().toString();
        // chat-smoke-20260817-165317.json -> chat-smoke-baseline.json
        int dashIdx = reportName.indexOf('-');
        int dotIdx = reportName.lastIndexOf('.');
        String suiteBase = dashIdx > 0
            ? reportName.substring(0, dashIdx)
            : (dotIdx > 0 ? reportName.substring(0, dotIdx) : reportName);
        if (dotIdx > 0) {
            suiteBase = suiteBase + "-baseline" + reportName.substring(dotIdx);
        } else {
            suiteBase = suiteBase + "-baseline.json";
        }
        Path baselinePath = baselineDir.resolve(suiteBase);
        Files.copy(reportPath, baselinePath, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return baselinePath.toAbsolutePath();
    }

    /**
     * 运行 suite 并与已有基线对比，返回对比结果路径。
     *
     * <p>对比报告写到 {@code evals/reports/compare/<baseline>-compare-<ts>.json}。</p>
     *
     * @param suitePath     当前 suite 路径
     * @param baselinePath  基线报告路径
     * @param limit         限制 case 数
     * @param offline       离线模式
     * @return 对比报告写入路径
     */
    public Path runSuiteAndCompare(Path suitePath, Path baselinePath, Integer limit, boolean offline)
            throws IOException {
        Path currentReportPath = runSuite(suitePath, limit, offline);
        return compareReports(baselinePath, currentReportPath);
    }

    /**
     * 对比两份已生成的报告，写入对比报告并返回路径。
     */
    public Path compareReports(Path baselinePath, Path currentPath) throws IOException {
        EvalReportComparator comparator = comparatorProvider.getIfAvailable();
        if (comparator == null) {
            throw new IllegalStateException("EvalReportComparator 不可用");
        }
        EvalCompareResult result = comparator.compare(baselinePath, currentPath);
        return comparator.writeCompareReport(result, baselinePath);
    }
}
