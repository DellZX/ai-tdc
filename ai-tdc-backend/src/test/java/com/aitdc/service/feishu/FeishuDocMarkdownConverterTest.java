package com.aitdc.service.feishu;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.aitdc.service.feishu.FeishuDocMarkdownConverter.BlockKind;
import com.aitdc.service.feishu.FeishuDocMarkdownConverter.DocBlock;
import com.aitdc.service.feishu.FeishuDocMarkdownConverter.InlineRun;

/**
 * Markdown → 飞书块解析器单元测试。
 */
class FeishuDocMarkdownConverterTest {

    @Test
    void nullAndBlankReturnEmpty() {
        assertThat(FeishuDocMarkdownConverter.parse(null)).isEmpty();
        assertThat(FeishuDocMarkdownConverter.parse("   \n  \n")).isEmpty();
    }

    @Test
    void headingLevels() {
        List<DocBlock> blocks = FeishuDocMarkdownConverter.parse("# 一级\n### 三级\n###### 六级");
        assertThat(blocks).hasSize(3);
        assertThat(blocks.get(0).kind).isEqualTo(BlockKind.HEADING);
        assertThat(blocks.get(0).headingLevel).isEqualTo(1);
        assertThat(blocks.get(1).headingLevel).isEqualTo(3);
        assertThat(blocks.get(2).headingLevel).isEqualTo(6);
        assertThat(blocks.get(0).inlines.get(0).text()).isEqualTo("一级");
    }

    @Test
    void listVariants() {
        List<DocBlock> blocks = FeishuDocMarkdownConverter.parse(
            "- 无序项\n* 星号项\n1. 有序项\n2) 圆括号\n- [ ] 未完成\n- [x] 已完成");
        assertThat(blocks).hasSize(6);
        assertThat(blocks.get(0).kind).isEqualTo(BlockKind.BULLET);
        assertThat(blocks.get(1).kind).isEqualTo(BlockKind.BULLET);
        assertThat(blocks.get(2).kind).isEqualTo(BlockKind.ORDERED);
        assertThat(blocks.get(3).kind).isEqualTo(BlockKind.ORDERED);
        assertThat(blocks.get(4).kind).isEqualTo(BlockKind.TODO);
        assertThat(blocks.get(4).todoDone).isFalse();
        assertThat(blocks.get(5).kind).isEqualTo(BlockKind.TODO);
        assertThat(blocks.get(5).todoDone).isTrue();
    }

    @Test
    void quoteDividerAndParagraph() {
        List<DocBlock> blocks = FeishuDocMarkdownConverter.parse("> 引用内容\n\n---\n\n普通段落");
        assertThat(blocks).hasSize(3);
        assertThat(blocks.get(0).kind).isEqualTo(BlockKind.QUOTE);
        assertThat(blocks.get(0).inlines.get(0).text()).isEqualTo("引用内容");
        assertThat(blocks.get(1).kind).isEqualTo(BlockKind.DIVIDER);
        assertThat(blocks.get(2).kind).isEqualTo(BlockKind.PARAGRAPH);
    }

    @Test
    void codeBlockKeepsRawLines() {
        List<DocBlock> blocks = FeishuDocMarkdownConverter.parse(
            "```java\npublic class A {\n  int x = 1; // **不解析行内**\n}\n```");
        assertThat(blocks).hasSize(1);
        assertThat(blocks.get(0).kind).isEqualTo(BlockKind.CODE);
        assertThat(blocks.get(0).codeText)
            .isEqualTo("public class A {\n  int x = 1; // **不解析行内**\n}");
    }

    @Test
    void unclosedCodeBlockTakesRest() {
        List<DocBlock> blocks = FeishuDocMarkdownConverter.parse("```\nline1\nline2");
        assertThat(blocks).hasSize(1);
        assertThat(blocks.get(0).codeText).isEqualTo("line1\nline2");
    }

    @Test
    void gfmTableBasic() {
        List<DocBlock> blocks = FeishuDocMarkdownConverter.parse(
            """
            | 渠道 | 播放量 |
            | --- | ---: |
            | QQ | 1000 |
            | 酷狗 | 2000 |
            """);
        assertThat(blocks).hasSize(1);
        DocBlock table = blocks.get(0);
        assertThat(table.kind).isEqualTo(BlockKind.TABLE);
        assertThat(table.tableRows).hasSize(3);
        assertThat(table.tableRows.get(0)).containsExactly("渠道", "播放量");
        assertThat(table.tableRows.get(1)).containsExactly("QQ", "1000");
        assertThat(table.isTableTruncated()).isFalse();
    }

    @Test
    void tableCellEscapeAndPadding() {
        List<DocBlock> blocks = FeishuDocMarkdownConverter.parse(
            """
            | a\\|b | c |
            | --- | --- |
            | 只有第一列 |
            """);
        DocBlock table = blocks.get(0);
        assertThat(table.tableRows.get(0)).containsExactly("a|b", "c");
        // 短行补齐为等长
        assertThat(table.tableRows.get(1)).containsExactly("只有第一列", "");
    }

    @Test
    void tableOverLimitTruncated() {
        StringBuilder md = new StringBuilder("| c0 | c1 | c2 | c3 | c4 | c5 | c6 | c7 | c8 | c9 |\n| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |\n");
        for (int i = 0; i < 30; i++) {
            md.append("| r").append(i).append(" | a | a | a | a | a | a | a | a | a |\n");
        }
        DocBlock table = FeishuDocMarkdownConverter.parse(md.toString()).get(0);
        assertThat(table.tableRows).hasSize(FeishuDocMarkdownConverter.MAX_TABLE_ROWS);
        assertThat(table.tableRows.get(0)).hasSize(FeishuDocMarkdownConverter.MAX_TABLE_COLS);
        assertThat(table.tableTotalRows).isEqualTo(31);
        assertThat(table.tableTotalCols).isEqualTo(10);
        assertThat(table.isTableTruncated()).isTrue();
        // 截取保留的是前 20 行
        assertThat(table.tableRows.get(1).get(0)).isEqualTo("r0");
        assertThat(table.tableRows.get(19).get(0)).isEqualTo("r18");
    }

    @Test
    void pipeLineWithoutSeparatorIsParagraph() {
        List<DocBlock> blocks = FeishuDocMarkdownConverter.parse("| 单行管道不是表格 |");
        assertThat(blocks).hasSize(1);
        assertThat(blocks.get(0).kind).isEqualTo(BlockKind.PARAGRAPH);
    }

    @Test
    void inlineStyles() {
        List<InlineRun> runs = FeishuDocMarkdownConverter.parseInline("前缀 **加粗** *斜体* `代码` [链接](https://a.b/c) 尾缀");
        assertThat(runs).hasSize(9); // 5 个样式片段 + 之间 4 段空白/纯文本
        assertThat(runs.get(0).text()).isEqualTo("前缀 ");
        assertThat(runs.get(1).text()).isEqualTo("加粗");
        assertThat(runs.get(1).bold()).isTrue();
        assertThat(runs.get(3).text()).isEqualTo("斜体");
        assertThat(runs.get(3).italic()).isTrue();
        assertThat(runs.get(5).text()).isEqualTo("代码");
        assertThat(runs.get(5).inlineCode()).isTrue();
        assertThat(runs.get(7).text()).isEqualTo("链接");
        assertThat(runs.get(7).link()).isEqualTo("https://a.b/c");
        assertThat(runs.get(8).text()).isEqualTo(" 尾缀");
    }

    @Test
    void unpairedMarkersKeptAsText() {
        List<InlineRun> runs = FeishuDocMarkdownConverter.parseInline("a ** b * c");
        assertThat(runs).hasSize(1);
        assertThat(runs.get(0).text()).isEqualTo("a ** b * c");
        assertThat(runs.get(0).bold()).isFalse();
    }

    @Test
    void mixedDocumentOrder() {
        List<DocBlock> blocks = FeishuDocMarkdownConverter.parse(
            """
            # 标题
            摘要段落
            - 要点一
            ## 数据
            | a | b |
            | --- | --- |
            | 1 | 2 |
            尾段
            """);
        assertThat(blocks.stream().map(b -> b.kind))
            .containsExactly(BlockKind.HEADING, BlockKind.PARAGRAPH, BlockKind.BULLET,
                BlockKind.HEADING, BlockKind.TABLE, BlockKind.PARAGRAPH);
    }
}
