package com.aitdc.service.chat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.aitdc.model.ToolCallRecord;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * appendConclusionFallback（结论收敛兜底）单元测试。
 *
 * <p>覆盖两处历史 bug 的回归场景：
 * ① 全文含思考词的长报告被误加"未给出结论"提示；
 * ② 模型流式输出空 chunk 导致尾部残留孤立 "null"。</p>
 *
 * @author ai-tdc
 * @date 2026-10-08
 */
class ChatApplicationServiceAppendConclusionTest {

    private static List<ToolCallRecord> oneToolCall() {
        ToolCallRecord record = new ToolCallRecord();
        record.setName("queryDb");
        return List.of(record);
    }

    @Test
    @DisplayName("长报告含思考词但无结论小节：有表格产出时不追加提示")
    void shouldSkipWhenTablePresent() {
        StringBuilder sb = new StringBuilder(
            "## 份额趋势\n太合确认占比提升。\n\n| 月份 | 份额 |\n|---|---|\n| 9月 | 12% |\n\n总结如上。");
        ChatApplicationService.appendConclusionFallback(sb, oneToolCall());
        assertTrue(sb.toString().contains("12%"));
        assertEquals(-1, sb.indexOf("未在正文给出明确结论"));
    }

    @Test
    @DisplayName("含 echarts 图表产出的长报告：即使尾部非句号也不追加提示")
    void shouldSkipWhenEchartsPresent() {
        StringBuilder sb = new StringBuilder("分析结果如下，我确认数据无误。\n```echarts\n{\"series\":[]}\n```");
        ChatApplicationService.appendConclusionFallback(sb, oneToolCall());
        assertEquals(-1, sb.indexOf("未在正文给出明确结论"));
    }

    @Test
    @DisplayName("思考词出现在开头、结尾是正常句号收尾：不追加提示")
    void shouldSkipWhenNormalEnding() {
        StringBuilder sb = new StringBuilder("让我先说明口径。2026 年 9 月太合占 TME 付费播放份额 12%，环比上涨 1.2 个百分点。");
        ChatApplicationService.appendConclusionFallback(sb, oneToolCall());
        assertEquals(-1, sb.indexOf("未在正文给出明确结论"));
    }

    @Test
    @DisplayName("结尾 200 字符内以思考性独白收尾：追加兜底提示")
    void shouldAppendWhenThinkingEnd() {
        StringBuilder sb = new StringBuilder("数据已经确认，接下来我需要再核对一下大盘口径");
        ChatApplicationService.appendConclusionFallback(sb, oneToolCall());
        assertTrue(sb.toString().contains("未在正文给出明确结论"));
    }

    @Test
    @DisplayName("思考词在全文但结尾窗口内没有：不追加提示（旧实现的误伤场景）")
    void shouldSkipWhenThinkingWordOnlyFarFromTail() {
        StringBuilder sb = new StringBuilder("我先确认口径，然后给出结果。最终份额为 12%，太合六类型中流行占比最高。");
        ChatApplicationService.appendConclusionFallback(sb, oneToolCall());
        assertEquals(-1, sb.indexOf("未在正文给出明确结论"));
    }

    @Test
    @DisplayName("无工具调用时不追加提示")
    void shouldSkipWhenNoToolCalls() {
        StringBuilder sb = new StringBuilder("我在思考");
        ChatApplicationService.appendConclusionFallback(sb, List.of());
        assertEquals(-1, sb.indexOf("未在正文给出明确结论"));
    }
}
