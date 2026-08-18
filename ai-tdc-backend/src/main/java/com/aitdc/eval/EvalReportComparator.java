package com.aitdc.eval;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * 评测报告对比器：把当前报告与基线报告按 case id 对齐，输出回归/改进明细。
 *
 * <p>纯 JSON 解析与对比，不依赖 Spring Bean，可独立单测。
 * 输入为两份 {@link EvalReport} 的 JSON 文件路径，输出 {@link EvalCompareResult}。</p>
 */
@Component
public class EvalReportComparator {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
        .findAndRegisterModules()
        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    /**
     * 对比两份报告 JSON 文件，返回对比结果。
     *
     * @param baselineReportPath 基线报告路径
     * @param currentReportPath  当前报告路径
     * @return 对比结果
     * @throws IOException 读取或解析失败
     */
    public EvalCompareResult compare(Path baselineReportPath, Path currentReportPath) throws IOException {
        EvalReport baseline = readReport(baselineReportPath);
        EvalReport current = readReport(currentReportPath);
        return compare(baseline, current);
    }

    /**
     * 对比两份内存中的报告对象。
     */
    public EvalCompareResult compare(EvalReport baseline, EvalReport current) {
        Map<String, EvalCaseResult> baselineMap = indexById(baseline.results());
        Map<String, EvalCaseResult> currentMap = indexById(current.results());

        List<String> regressions = new ArrayList<>();
        List<String> improvements = new ArrayList<>();
        List<String> addedCases = new ArrayList<>();
        List<String> removedCases = new ArrayList<>();
        List<EvalCompareResult.CaseDiff> caseDiffs = new ArrayList<>();

        // 用例并集：保留基线+当前所有 id，按 id 字典序稳定输出
        List<String> allIds = new ArrayList<>(unionKeys(baselineMap, currentMap));

        for (String id : allIds) {
            EvalCaseResult baseResult = baselineMap.get(id);
            EvalCaseResult currResult = currentMap.get(id);

            Boolean basePassed = baseResult == null ? null : baseResult.passed();
            Boolean currPassed = currResult == null ? null : currResult.passed();
            double baseCoverage = baseResult == null ? 0D : baseResult.keywordCoverage();
            double currCoverage = currResult == null ? 0D : currResult.keywordCoverage();
            double delta = currCoverage - baseCoverage;

            String status = resolveStatus(basePassed, currPassed, delta);
            if ("regression".equals(status)) {
                regressions.add(id);
            } else if ("improvement".equals(status)) {
                improvements.add(id);
            } else if ("added".equals(status)) {
                addedCases.add(id);
            } else if ("removed".equals(status)) {
                removedCases.add(id);
            }

            caseDiffs.add(new EvalCompareResult.CaseDiff(
                id, basePassed, currPassed, baseCoverage, currCoverage, delta, status));
        }

        double deltaCoverage = current.averageCoverage() - baseline.averageCoverage();
        double baselinePassRate = baseline.totalCases() == 0 ? 0D
            : (double) baseline.passedCases() / baseline.totalCases();
        double currentPassRate = current.totalCases() == 0 ? 0D
            : (double) current.passedCases() / current.totalCases();
        double deltaPassRate = currentPassRate - baselinePassRate;
        double deltaLatencyMs = current.averageLatencyMs() - baseline.averageLatencyMs();

        return new EvalCompareResult(
            baseline.suiteName(),
            current.suiteName(),
            deltaCoverage,
            deltaPassRate,
            deltaLatencyMs,
            regressions,
            improvements,
            addedCases,
            removedCases,
            caseDiffs
        );
    }

    /**
     * 把对比结果写入文件，返回写入路径。
     */
    public Path writeCompareReport(EvalCompareResult result, Path baselinePath) throws IOException {
        Path compareDir = Path.of("evals", "reports", "compare");
        Files.createDirectories(compareDir);
        String baseName = baselinePath.getFileName().toString();
        int dotIdx = baseName.lastIndexOf('.');
        if (dotIdx > 0) {
            baseName = baseName.substring(0, dotIdx);
        }
        Path comparePath = compareDir.resolve(
            baseName + "-compare-" + java.time.LocalDateTime.now()
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".json");
        Files.writeString(
            comparePath,
            OBJECT_MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(result),
            StandardCharsets.UTF_8);
        return comparePath.toAbsolutePath();
    }

    private EvalReport readReport(Path path) throws IOException {
        return OBJECT_MAPPER.readValue(Files.readString(path, StandardCharsets.UTF_8), EvalReport.class);
    }

    private Map<String, EvalCaseResult> indexById(List<EvalCaseResult> results) {
        Map<String, EvalCaseResult> map = new LinkedHashMap<>();
        if (results == null) {
            return map;
        }
        for (EvalCaseResult result : results) {
            if (result != null && result.id() != null) {
                map.put(result.id(), result);
            }
        }
        return map;
    }

    private List<String> unionKeys(Map<String, EvalCaseResult> a, Map<String, EvalCaseResult> b) {
        List<String> keys = new ArrayList<>();
        // 先放基线（按出现顺序），再放当前新增
        for (String key : a.keySet()) {
            if (!keys.contains(key)) {
                keys.add(key);
            }
        }
        for (String key : b.keySet()) {
            if (!keys.contains(key)) {
                keys.add(key);
            }
        }
        return keys;
    }

    /**
     * 判定单条用例的对比状态。
     *
     * <p>判定规则：
     * <ul>
     *   <li>added: 基线无、当前有</li>
     *   <li>removed: 基线有、当前无</li>
     *   <li>improvement: 当前通过率提升（false→true 或 覆盖率上升 ≥ 0.05）</li>
     *   <li>regression: 当前通过率下降（true→false 或 覆盖率下降 ≤ -0.05）</li>
     *   <li>unchanged: 其他</li>
     * </ul>
     */
    private String resolveStatus(Boolean basePassed, Boolean currPassed, double delta) {
        if (basePassed == null && currPassed != null) {
            return "added";
        }
        if (basePassed != null && currPassed == null) {
            return "removed";
        }
        if (basePassed != null && currPassed != null) {
            if (!basePassed && currPassed) {
                return "improvement";
            }
            if (basePassed && !currPassed) {
                return "regression";
            }
            if (delta >= 0.05) {
                return "improvement";
            }
            if (delta <= -0.05) {
                return "regression";
            }
        }
        return "unchanged";
    }
}
