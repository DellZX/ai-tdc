package com.aitdc.rag;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MarkdownChunker 表格感知分块单测：表格原子块不与正文混切、
 * 超长表格按行分片且每片重复表头、无表格场景零回归。
 *
 * @author ai-tdc
 * @date 2026-10-21
 */
class MarkdownChunkerTableTest {

    private final MarkdownChunker chunker = new MarkdownChunker(500, 50, true, 2000);

    @Test
    @DisplayName("无表格短文本：保持原行为整段成块")
    void shouldKeepOriginalBehaviorWithoutTable() {
        List<Chunk> chunks = chunker.split("这是一段普通文本，不足一个 chunk 的大小。");
        assertEquals(1, chunks.size());
        assertTrue(chunks.get(0).content().contains("普通文本"));
    }

    @Test
    @DisplayName("表格原子块：表格行不与正文混切，数据行不丢失")
    void shouldKeepTableAsAtomicBlock() {
        // 正文约 400 字 + 30 行数据表格（约 1000 字符），总长超 chunkSize=500，触发切分
        StringBuilder text = new StringBuilder("## 销售数据\n");
        text.append("本季度销售数据如下，各区域明细见表格，数据来源为财务系统。".repeat(14));
        text.append('\n');
        text.append("| 区域 | 销售额 | 同比 |\n| --- | --- | --- |\n");
        for (int i = 0; i < 30; i++) {
            text.append("| 区域").append(i).append(" | 1234567 | 12.5% |\n");
        }
        List<Chunk> chunks = chunker.split(text.toString());

        assertFalse(chunks.isEmpty());
        // 所有含表格行的块：非空行必须全部是表格行，不允许混入正文
        for (Chunk chunk : chunks) {
            boolean hasTableRow = chunk.content().lines().anyMatch(l -> l.trim().startsWith("|"));
            if (hasTableRow) {
                for (String line : chunk.content().split("\n")) {
                    String t = line.trim();
                    assertTrue(t.startsWith("|") || t.isEmpty(), "表格块混入正文行: " + t);
                }
            }
        }
        // 表格数据行不丢失
        String all = String.join("\n", chunks.stream().map(Chunk::content).toList());
        assertTrue(all.contains("| 区域29 | 1234567 | 12.5% |"));
    }

    @Test
    @DisplayName("超长表格按行分片，每片重复表头且不超 maxSize")
    void shouldSplitOversizedTableWithRepeatedHeader() {
        StringBuilder table = new StringBuilder("| 指标 | 数值 | 说明 |\n| --- | --- | --- |\n");
        // 100 行 x 约 35 字符 ≈ 3500+ 字符，超 maxSize=2000，必须分片
        for (int i = 0; i < 100; i++) {
            table.append("| 指标").append(i).append(" | 98.76 | 备注说明信息若干内容 |\n");
        }
        List<Chunk> chunks = chunker.split(table.toString());

        assertTrue(chunks.size() >= 2, "超长表格应分片");
        for (Chunk chunk : chunks) {
            // 每个分片都以表头行开头并携带分隔行，脱离上下文仍可读
            assertTrue(chunk.content().startsWith("| 指标 | 数值 | 说明 |"),
                    "分片缺少表头: " + chunk.content().substring(0, Math.min(40, chunk.content().length())));
            assertTrue(chunk.content().contains("| --- | --- | --- |"));
            assertTrue(chunk.content().length() <= 2000, "分片超过 maxSize");
        }
        // 数据行不丢失
        String all = String.join("\n", chunks.stream().map(Chunk::content).toList());
        for (int i = 0; i < 100; i++) {
            assertTrue(all.contains("| 指标" + i + " | 98.76 | 备注说明信息若干内容 |"));
        }
    }

    @Test
    @DisplayName("正常长度表格整块成 chunk，不参与句子切分")
    void shouldKeepShortTableWhole() {
        StringBuilder table = new StringBuilder("| 名称 | 数量 |\n| --- | --- |\n");
        for (int i = 0; i < 10; i++) {
            table.append("| 项目").append(i).append(" | ").append(i).append(" |\n");
        }
        List<Chunk> chunks = chunker.split(table.toString());

        assertEquals(1, chunks.size());
        assertEquals(table.toString().trim(), chunks.get(0).content());
    }
}
