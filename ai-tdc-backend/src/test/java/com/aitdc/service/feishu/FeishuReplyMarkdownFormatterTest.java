package com.aitdc.service.feishu;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link FeishuReplyMarkdownFormatter} 单元测试:用线上真实模型输出形态验证
 * echarts 块 → GFM 表格的转换、容错与流式半截块处理。
 *
 * @author ai-tdc
 * @date 2026-11-02
 */
class FeishuReplyMarkdownFormatterTest {

    private final FeishuReplyMarkdownFormatter formatter = new FeishuReplyMarkdownFormatter();

    @Test
    @DisplayName("bar 图含 JS 函数与多行 JSON(截图真实形态)→ 转出类目×系列表格")
    void shouldConvertBarWithJsFunction() {
        String reply = "《心安之地》上周末播放量结论。\n\n```echarts\n"
            + "{\n"
            + "  \"tooltip\": { \"trigger\": \"axis\" },\n"
            + "  \"legend\": { \"data\": [\"TME 总播放量\"] },\n"
            + "  \"xAxis\": { \"type\": \"category\", \"data\": [\"10-26 周日\", \"10-27 周一\", \"10-31 周六\", \"11-01 周日\"] },\n"
            + "  \"series\": [\n"
            + "    {\n"
            + "      \"type\": \"bar\",\n"
            + "      \"name\": \"TME 总播放量\",\n"
            + "      \"data\": [75089, 87116, 68587, 66391],\n"
            + "      \"label\": { \"show\": true, \"position\": \"top\" },\n"
            + "      \"itemStyle\": {\n"
            + "        \"color\": function (p) { return p.dataIndex >= 3 ? \"#ee6666\" : \"#5470c6\" }\n"
            + "      }\n"
            + "    }\n"
            + "  ]\n"
            + "}\n"
            + "```\n\n以上。";
        String out = formatter.format(reply);

        assertThat(out).doesNotContain("```echarts").doesNotContain("function");
        assertThat(out).contains("| 类目 | TME 总播放量 |");
        assertThat(out).contains("| 10-26 周日 | 75089 |");
        assertThat(out).contains("| 11-01 周日 | 66391 |");
        // 前后正文原样保留
        assertThat(out).startsWith("《心安之地》上周末播放量结论。").endsWith("以上。");
    }

    @Test
    @DisplayName("pie 图 name/value 数据 → 名称/数值两列表格")
    void shouldConvertPie() {
        String reply = "```echarts\n"
            + "{ \"series\": [ { \"type\": \"pie\", \"data\": [ {\"name\": \"QQ音乐\", \"value\": 60}, {\"name\": \"酷狗\", \"value\": 40} ] } ] }\n"
            + "```";
        String out = formatter.format(reply);

        assertThat(out).contains("| 名称 | 数值 |");
        assertThat(out).contains("| QQ音乐 | 60 |").contains("| 酷狗 | 40 |");
    }

    @Test
    @DisplayName("多系列 line 图 → 每系列一列")
    void shouldConvertMultiSeriesLine() {
        String reply = "```echarts\n"
            + "{ \"xAxis\": { \"data\": [\"10-30\", \"10-31\"] },\n"
            + "  \"series\": [ {\"type\": \"line\", \"name\": \"周六\", \"data\": [100, 200]},\n"
            + "               {\"type\": \"line\", \"name\": \"周日\", \"data\": [90, 180]} ] }\n"
            + "```";
        String out = formatter.format(reply);

        assertThat(out).contains("| 类目 | 周六 | 周日 |");
        assertThat(out).contains("| 10-30 | 100 | 90 |");
        assertThat(out).contains("| 10-31 | 200 | 180 |");
    }

    @Test
    @DisplayName("非法 JSON → 保留原代码块兜底")
    void shouldKeepOriginalOnInvalidJson() {
        String original = "```echarts\n{ 这不是 JSON }\n```";
        assertThat(formatter.format("前文\n" + original + "\n后文")).contains(original);
    }

    @Test
    @DisplayName("流式半截块(围栏未闭合)→ 截断不闪 JSON")
    void shouldStripUnclosedFence() {
        String partial = "结论先行:数据如下。\n\n```echarts\n{ \"xAxis\": { \"dat";
        String out = formatter.format(partial);

        assertThat(out).doesNotContain("```echarts").doesNotContain("xAxis");
        assertThat(out).startsWith("结论先行:数据如下。");
    }

    @Test
    @DisplayName("无 echarts 块的普通回复原样返回")
    void shouldReturnPlainTextUntouched() {
        String plain = "## 结论\n\n| A | B |\n| --- | --- |\n| 1 | 2 |";
        assertThat(formatter.format(plain)).isEqualTo(plain);
    }
}
