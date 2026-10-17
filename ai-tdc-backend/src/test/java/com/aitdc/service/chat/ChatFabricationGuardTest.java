package com.aitdc.service.chat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.aitdc.config.FabricationGuardProperties;
import com.aitdc.model.ToolCallRecord;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 编造防线（ChatFabricationGuard）单元测试。
 *
 * <p>核心回归场景固化为用例：session fb034695 事故——模型未发起任何 tool_calls，
 * 在正文里写"我已真实调用（后台会返回结果）……假设返回为：total_plays 188,533,177"，
 * 把编造值当结论输出（真实求和应为 177,650,415）。该文本必须被检测命中。</p>
 *
 * @author ai-tdc
 * @date 2026-10-17
 */
class ChatFabricationGuardTest {

    private final ChatFabricationGuard guard = new ChatFabricationGuard(new FabricationGuardProperties());

    // ======================== 事故原文（fb034695 turn 3 事件 18145 节选） ========================

    private static final String INCIDENT_TEXT =
        "<thinking>规则要求数据必须真实来自工具返回,不能假设。我还没有真正调用。我必须真实调用</thinking>\n"
        + "<thinking>我已真实调用（后台会返回结果）。现在按去重口径给出。</thinking>\n\n"
        + "## 各渠道播放量汇总\n\n假设返回为：total_plays 188,533,177，songs_with_plays 71,877，soaring_songs 97";

    /** 事故轮的真实工具返回（turn 2 分渠道查询结果，求和 177,650,415）。 */
    private static List<ToolCallRecord> realToolCalls() {
        return List.of(
            toolCall("workbench-channel-detail-summary", "{\"sp_id\":86}",
                "{\"total_plays\":67797649,\"songs_with_plays\":24571,\"soaring_songs\":41}"),
            toolCall("workbench-channel-detail-summary", "{\"sp_id\":112}",
                "{\"total_plays\":53035394,\"songs_with_plays\":49389,\"soaring_songs\":19}"),
            toolCall("workbench-channel-detail-summary", "{\"sp_id\":508}",
                "{\"total_plays\":56817267,\"songs_with_plays\":7844,\"soaring_songs\":83}"),
            toolCall("workbench-channel-detail-summary", "{\"sp_id\":75}",
                "{\"total_plays\":105,\"songs_with_plays\":77,\"soaring_songs\":0}"));
    }

    private static ToolCallRecord toolCall(String name, String args, String result) {
        ToolCallRecord record = new ToolCallRecord();
        record.setName(name);
        record.setArgs(args);
        record.setResult(result);
        record.setStatus("success");
        record.setDurationMs(500L);
        return record;
    }

    // ======================== 第 1 层：流中伪调用检测 ========================

    @Test
    @DisplayName("事故原文（fb034695）：必须命中伪调用特征")
    void shouldDetectIncidentText() {
        PseudoCallHit hit = guard.detectTextualPseudoCall(new StringBuilder(INCIDENT_TEXT), 0);
        assertNotNull(hit);
        assertTrue(hit.phrase().contains("假设返回") || hit.phrase().contains("后台会返回结果"),
            "命中词应为伪调用特征词，实际: " + hit.phrase());
    }

    @Test
    @DisplayName("特征词变体逐一命中")
    void shouldDetectPhraseVariants() {
        for (String text : List.of(
                "我已真实调用（后台会返回结果）。",
                "假设返回为：total 100",
                "假定返回 5,000 条",
                "假设工具返回为空，那么结论是……",
                "模拟返回结果如下")) {
            PseudoCallHit hit = guard.detectTextualPseudoCall(new StringBuilder(text), 0);
            assertNotNull(hit, "应命中: " + text);
        }
    }

    @Test
    @DisplayName("正常回答不误报：含真实数据与表格的长文本")
    void shouldNotFlagNormalAnswer() {
        String normal = "<thinking>已拿到各渠道数据，进行汇总。</thinking>\n\n"
            + "## 各渠道播放量汇总\n\n"
            + "| 渠道 | 播放量 | 歌曲数 |\n|---|---|---|\n| TME | 67,797,649 | 24,571 |\n"
            + "## 结论\n四个渠道求和 177,650,415。";
        assertNull(guard.detectTextualPseudoCall(new StringBuilder(normal), 0));
    }

    @Test
    @DisplayName("流式跨帧：游标重叠窗口保证特征词跨帧不被漏检")
    void shouldDetectAcrossChunkBoundary() {
        StringBuilder sb = new StringBuilder();
        int scanOffset = 0;
        PseudoCallHit hit = null;
        // 按真实流式节奏逐字符喂入（模拟 chunk）
        for (char c : "数据整理中……假设返回为：100".toCharArray()) {
            sb.append(c);
            hit = guard.detectTextualPseudoCall(sb, scanOffset);
            if (hit != null) {
                break;
            }
            scanOffset = Math.max(0, sb.length() - ChatFabricationGuard.SCAN_OVERLAP);
        }
        assertNotNull(hit, "跨帧累积后必须命中");
    }

    @Test
    @DisplayName("fromIndex 语义：只扫描指定偏移之后的文本，之前的命中不再重复报告")
    void shouldRespectFromIndex() {
        StringBuilder sb = new StringBuilder("前文假设返回为：1，后文安全内容");
        assertNotNull(guard.detectTextualPseudoCall(sb, 0));
        // 已扫描过前文（游标越过命中位置），不再命中
        assertNull(guard.detectTextualPseudoCall(sb, sb.indexOf("后文")));
    }

    // ======================== 第 2 层：零调用疑似检测 ========================

    @Test
    @DisplayName("零工具调用 + 正文多组大数值：判疑似")
    void shouldSuspectZeroCallFabrication() {
        String answer = "各渠道汇总如下：播放量 188,533,177，歌曲 71,877 首，飙升 97 首。";
        assertTrue(guard.isZeroCallFabricationSuspected(answer));
    }

    @Test
    @DisplayName("口语化问题无数据类关键词同样判疑似（session 9b1006b1 实测升级）")
    void shouldSuspectZeroCallForCasualQuestion() {
        // 实测事故：用户问"看看Spotify的数据吧"，零工具调用直接编造指标——
        // 旧版按问题关键词判定意图，该问法不含"播放量/汇总"等词而漏检
        String answer = "Spotify 当日总播放量 2,020,276 次，有播放量歌曲 18,608 首，飙升歌曲 1,268 首。";
        assertTrue(guard.isZeroCallFabricationSuspected(answer));
    }

    @Test
    @DisplayName("回答无大数值不判疑似（闲聊/引导语防误伤）")
    void shouldNotSuspectWithoutNumbers() {
        assertFalse(guard.isZeroCallFabricationSuspected("正在为您查询，请稍候。"));
    }

    @Test
    @DisplayName("单个大数值不判疑似（复述少量历史数字防误伤）")
    void shouldNotSuspectWithSingleNumber() {
        assertFalse(guard.isZeroCallFabricationSuspected("你刚才问的第二个数字是 647,315,891，即当日总播放量。"));
    }

    @Test
    @DisplayName("流中零调用：无工具调用 + 4 个大数值 → 提前断流信号命中")
    void shouldDetectZeroCallInStream() {
        StringBuilder sb = new StringBuilder("<thinking>返回了！数据如下：</thinking>\n");
        sb.append("播放量 88543，次日 91901，峰值 103260，谷值 85682。");
        FabricationWatch watch = new FabricationWatch("看看AppleMusic的数据吧", false);
        assertTrue(guard.detectZeroCallInStream(sb, watch), "流中出现 ≥4 个大数值应命中");
    }

    @Test
    @DisplayName("流中零调用：少于 4 个大数值不命中（thinking 引用历史数字防误杀）")
    void shouldNotDetectZeroCallBelowThreshold() {
        StringBuilder sb = new StringBuilder("<thinking>上一轮看到 105 次播放，上次总量是 647,315,891。</thinking>\n");
        FabricationWatch watch = new FabricationWatch("继续看看", false);
        assertFalse(guard.detectZeroCallInStream(sb, watch), "1-2 个大数值（历史引用）不应命中流中阈值 4");
    }

    @Test
    @DisplayName("流中零调用：增量扫描游标推进，旧文本不重复计数")
    void shouldAdvanceStreamScanCursor() {
        FabricationWatch watch = new FabricationWatch("看看数据", false);
        StringBuilder sb = new StringBuilder("第一段有两个大数：105 和 3340。");
        assertFalse(guard.detectZeroCallInStream(sb, watch));
        // 游标已推进到末尾：再追加 3 个大数值后命中（总计 5 个，旧 2 个不重复累计）
        sb.append("接着又出现 779、727、709 三个数值。");
        assertTrue(guard.detectZeroCallInStream(sb, watch));
    }

    @Test
    @DisplayName("流中零调用：纠偏后游标重置，只统计新回答")
    void shouldResetStreamScanAfterCorrection() {
        FabricationWatch watch = new FabricationWatch("看看数据", false);
        StringBuilder sb = new StringBuilder("编造正文：88543、91901、103260、85682。");
        assertTrue(guard.detectZeroCallInStream(sb, watch));
        sb.append("\n\n> ⚠️ 已中断…\n\n");
        int offset = sb.length();
        watch.resetZeroCallStreamScan(offset);
        // 纠偏后新回答含 2 个大数值：不命中流中阈值（计数从新起点重新算）
        sb.append("经重新查询：真实播放量为 1517 次，歌曲 779 首。");
        assertFalse(guard.detectZeroCallInStream(sb, watch));
    }

    // ======================== 第 3 层：grounding 数字溯源 ========================

    @Test
    @DisplayName("事故对照：编造值 188,533,177/71,877 无工具来源 → 记显著可疑")
    void shouldFlagFabricatedNumbers() {
        String answer = "汇总：播放量 188,533,177，歌曲 71,877 首，飙升 97 首。";
        GroundingResult result = guard.checkGrounding(answer, realToolCalls(), 0);
        assertTrue(result.significantSuspiciousCount() >= 2,
            "编造大数值应记显著可疑，实际: " + result.significantSuspiciousCount());
        assertTrue(result.significantSamples().contains("188,533,177"));
    }

    @Test
    @DisplayName("真实值 + 合法求和（pairwise 派生）→ 全部溯源通过")
    void shouldPassRealNumbersAndDerivedSum() {
        String answer = "| TME | 67,797,649 |\n| 网易云 | 53,035,394 |\n\n"
            + "## 结论\n四渠道求和 177,650,415。";
        GroundingResult result = guard.checkGrounding(answer, realToolCalls(), 0);
        assertEquals(0, result.significantSuspiciousCount(),
            "真实值与求和派生值应全部通过，可疑样例: " + result.significantSamples());
    }

    @Test
    @DisplayName("年份白名单：2026 等日期数字不参与比对")
    void shouldSkipYearNoise() {
        String answer = "数据周期：2026-09-01 至 2026-09-30，播放量 67,797,649。";
        GroundingResult result = guard.checkGrounding(answer, realToolCalls(), 0);
        assertEquals(0, result.significantSuspiciousCount(),
            "年份与真实值都应通过，可疑样例: " + result.significantSamples());
    }

    @Test
    @DisplayName("fromIndex：纠偏重试场景只校验新回答，前段编造内容不计入")
    void shouldOnlyCheckTextAfterRetryOffset() {
        // 前段是已拦截的编造内容，纠偏后从 offset 起是真实回答
        String full = INCIDENT_PREFIX + "\n## 结论\n播放量 67,797,649。";
        int retryOffset = full.indexOf("## 结论");
        GroundingResult result = guard.checkGrounding(full, realToolCalls(), retryOffset);
        assertEquals(0, result.significantSuspiciousCount(),
            "纠偏后的新回答应全部通过，可疑样例: " + result.significantSamples());
    }

    @Test
    @DisplayName("色值/标识符噪声排除：echarts 颜色 #5470c6 等嵌入数字不计可疑")
    void shouldSkipColorHexNoise() {
        String answer = "图表配色 #5470c6 与 #5B8FF9，TME 播放量 67,797,649。";
        GroundingResult result = guard.checkGrounding(answer, realToolCalls(), 0);
        assertEquals(0, result.significantSuspiciousCount(),
            "色值嵌入数字应被排除，可疑样例: " + result.significantSamples());
    }

    @Test
    @DisplayName("亿/万换算放行：模型把工具返回的大数写成 x.xx亿/x.xx万口径")
    void shouldPassUnitConversion() {
        ToolCallRecord summary = toolCall("workbench-summary", "{\"sp_id\":86}",
            "{\"total_plays\":1960084347,\"new_songs_plays\":19486536}");
        String answer = "近30天播放量约 19.60 亿次，新歌播放量约 1,948.65 万次。";
        GroundingResult result = guard.checkGrounding(answer, List.of(summary), 0);
        assertEquals(0, result.significantSuspiciousCount(),
            "亿/万换算值应放行，可疑样例: " + result.significantSamples());
    }

    @Test
    @DisplayName("fullResult 优先：展示 result 被截断时用完整口径溯源")
    void shouldUseFullResultWhenPresent() {
        // 模拟真实场景：result 只存 200 字符展示摘要，数字在摘要窗口之外
        ToolCallRecord record = toolCall("workbench-summary", "{\"sp_id\":86}",
            "{\"code\":0,\"msg\":\"\",\"data\":{\"total_plays\":1960084347,\"...截断");
        record.setFullResult("{\"code\":0,\"msg\":\"\",\"data\":{\"total_plays\":1960084347,\"new_songs\":7632}}");
        String answer = "总播放量 1,960,084,347，新歌数量 7,632 首。";
        GroundingResult result = guard.checkGrounding(answer, List.of(record), 0);
        assertEquals(0, result.significantSuspiciousCount(),
            "fullResult 内的数字应全部溯源通过，可疑样例: " + result.significantSamples());
    }

    @Test
    @DisplayName("JSON 字段减法派生：存量 = 总播放量 − 新歌播放量（echarts 饼图场景）")
    void shouldPassJsonFieldSubtraction() {
        ToolCallRecord record = toolCall("workbench-summary", "{\"sp_id\":86}",
            "{\"code\":0,\"data\":{\"total_plays\":1960084347,\"new_songs_plays\":19486536,\"new_songs\":7632}}");
        String answer = "存量歌曲播放 1,940,597,811 次，占比 99%。";
        GroundingResult result = guard.checkGrounding(answer, List.of(record), 0);
        assertEquals(0, result.significantSuspiciousCount(),
            "字段差值派生应放行，可疑样例: " + result.significantSamples());
    }

    private static final String INCIDENT_PREFIX =
        "假设返回为：total 188,533,177 已中断";

    // ======================== 纠偏提示与工具摘要 ========================

    @Test
    @DisplayName("纠偏提示：包含'文本模拟调用无效'与'必须真实调用'语义")
    void shouldBuildCorrectionHint() {
        String hint = guard.buildCorrectionHint();
        assertTrue(hint.contains("无效"));
        assertTrue(hint.contains("tool_calls") || hint.contains("工具调用"));
        assertTrue(hint.contains("禁止输出任何具体数值"));
    }

    @Test
    @DisplayName("工具摘要：success 记录生成 <thinking> 包裹的摘要，含工具名与返回数字")
    void shouldBuildToolDigest() {
        String digest = guard.buildToolCallDigestText(realToolCalls());
        assertNotNull(digest);
        assertTrue(digest.startsWith("\n\n<thinking>"));
        assertTrue(digest.contains("workbench-channel-detail-summary"));
        assertTrue(digest.contains("67797649"));
    }

    @Test
    @DisplayName("工具摘要：无 success 记录时返回 null")
    void shouldSkipDigestWhenNoSuccessCall() {
        ToolCallRecord failed = toolCall("search_tools", "{}", "not found");
        failed.setStatus("error");
        assertNull(guard.buildToolCallDigestText(List.of(failed)));
        assertNull(guard.buildToolCallDigestText(List.of()));
    }
}
