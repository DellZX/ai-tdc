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
 * RAG 检索评测报告对比器：复用 {@link EvalReportComparator} 的设计思路，
 * 但对比维度从"覆盖率 + passed"切换为"Recall@K + HitRate + MRR"。
 *
 * <p>回归判定规则（基于 Recall@K 差值）：
 * <ul>
 *   <li>delta ≤ -0.1：regression（召回率下降 ≥ 10%）</li>
 *   <li>delta ≥ 0.1：improvement（召回率上升 ≥ 10%）</li>
 *   <li>added：基线无、当前有</li>
 *   <li>removed：基线有、当前无</li>
 *   <li>其他：unchanged</li>
 * </ul>
 *
 * <p>阈值 0.1 的考量：RAG 检索对召回率比较敏感，10% 的波动通常意味着 embedding 模型
 * 或 chunk 策略发生变化，值得重点关注。比端到端 0.05 阈值更宽松，因为 RAG 检索结果
 * 本身有随机性（HNSW 索引的近似查询）。</p>
 */
@Component
public class RagEvalReportComparator {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
        .findAndRegisterModules()
        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    /** Recall@K 差值阈值：|delta| ≥ 此值才判定为 regression/improvement */
    private static final double RECALL_DELTA_THRESHOLD = 0.1;

    /** 用例不存在时的占位值（避免与真实 0.0 混淆） */
    private static final double MISSING = -1D;

    /**
     * 对比两份 RAG 报告 JSON 文件。
     */
    public RagEvalCompareResult compare(Path baselineReportPath, Path currentReportPath) throws IOException {
        RagEvalReport baseline = readReport(baselineReportPath);
        RagEvalReport current = readReport(currentReportPath);
        return compare(baseline, current);
    }

    /**
     * 对比两份内存中的 RAG 报告对象。
     */
    public RagEvalCompareResult compare(RagEvalReport baseline, RagEvalReport current) {
        Map<String, RagEvalCaseResult> baselineMap = indexById(baseline.results());
        Map<String, RagEvalCaseResult> currentMap = indexById(current.results());

        List<String> regressions = new ArrayList<>();
        List<String> improvements = new ArrayList<>();
        List<String> addedCases = new ArrayList<>();
        List<String> removedCases = new ArrayList<>();
        List<RagEvalCompareResult.CaseDiff> caseDiffs = new ArrayList<>();

        List<String> allIds = new ArrayList<>(unionKeys(baselineMap, currentMap));
        for (String id : allIds) {
            RagEvalCaseResult baseResult = baselineMap.get(id);
            RagEvalCaseResult currResult = currentMap.get(id);

            double baseRecall = baseResult == null ? MISSING : baseResult.recallAtK();
            double currRecall = currResult == null ? MISSING : currResult.recallAtK();
            double baseHitRate = baseResult == null ? MISSING : baseResult.hitRate();
            double currHitRate = currResult == null ? MISSING : currResult.hitRate();
            double baseMrr = baseResult == null ? MISSING : baseResult.mrr();
            double currMrr = currResult == null ? MISSING : currResult.mrr();

            // delta 只在两侧都有时才有意义，否则填 0
            double deltaRecall = (baseResult == null || currResult == null) ? 0D : currRecall - baseRecall;
            String status = resolveStatus(baseResult == null, currResult == null, deltaRecall);

            if ("regression".equals(status)) {
                regressions.add(id);
            } else if ("improvement".equals(status)) {
                improvements.add(id);
            } else if ("added".equals(status)) {
                addedCases.add(id);
            } else if ("removed".equals(status)) {
                removedCases.add(id);
            }

            caseDiffs.add(new RagEvalCompareResult.CaseDiff(
                id, baseRecall, currRecall, deltaRecall,
                baseHitRate, currHitRate, baseMrr, currMrr, status));
        }

        return new RagEvalCompareResult(
            baseline.suiteName(),
            current.suiteName(),
            current.averageRecallAtK() - baseline.averageRecallAtK(),
            current.averageHitRate() - baseline.averageHitRate(),
            current.averageMrr() - baseline.averageMrr(),
            current.averageLatencyMs() - baseline.averageLatencyMs(),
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
    public Path writeCompareReport(RagEvalCompareResult result, Path baselinePath) throws IOException {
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

    private RagEvalReport readReport(Path path) throws IOException {
        return OBJECT_MAPPER.readValue(Files.readString(path, StandardCharsets.UTF_8), RagEvalReport.class);
    }

    private Map<String, RagEvalCaseResult> indexById(List<RagEvalCaseResult> results) {
        Map<String, RagEvalCaseResult> map = new LinkedHashMap<>();
        if (results == null) {
            return map;
        }
        for (RagEvalCaseResult result : results) {
            if (result != null && result.id() != null) {
                map.put(result.id(), result);
            }
        }
        return map;
    }

    private List<String> unionKeys(Map<String, RagEvalCaseResult> a, Map<String, RagEvalCaseResult> b) {
        List<String> keys = new ArrayList<>();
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
     * 判定单条 RAG 用例的对比状态。
     *
     * <p>判定规则（基于 Recall@K 差值）：
     * <ul>
     *   <li>added: 基线无、当前有</li>
     *   <li>removed: 基线有、当前无</li>
     *   <li>improvement: Recall@K 上升 ≥ 0.1</li>
     *   <li>regression: Recall@K 下降 ≤ -0.1</li>
     *   <li>unchanged: 其他</li>
     * </ul>
     */
    private String resolveStatus(boolean baselineMissing, boolean currentMissing, double deltaRecall) {
        if (baselineMissing && !currentMissing) {
            return "added";
        }
        if (!baselineMissing && currentMissing) {
            return "removed";
        }
        if (!baselineMissing && !currentMissing) {
            if (deltaRecall >= RECALL_DELTA_THRESHOLD) {
                return "improvement";
            }
            if (deltaRecall <= -RECALL_DELTA_THRESHOLD) {
                return "regression";
            }
        }
        return "unchanged";
    }
}
