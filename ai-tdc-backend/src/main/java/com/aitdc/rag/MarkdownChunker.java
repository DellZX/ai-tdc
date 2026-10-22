package com.aitdc.rag;

import java.util.ArrayList;
import java.util.List;

/**
 * 文本分块器：支持 Markdown 标题感知 + overlap + 长段落二次切分。
 *
 * <p>分块策略（对标 LangChain RecursiveCharacterTextSplitter + MarkdownHeaderTextSplitter）：
 * <ol>
 *   <li>如果 headingAware=true：按 Markdown 标题行（# / ## / ### ...）切段，
 *       每段带上所属标题路径作为 heading 元信息。</li>
 *   <li>每段内的连续 {@code |} 开头行视为 Markdown 表格原子块：表格不参与句子切分，
 *       保证行列结构完整；超长表格按行分片并重复表头。</li>
 *   <li>普通文本段如果 &lt;= chunkSize，直接成一块；如果 &gt; chunkSize，按句子切分，
 *       累积到接近 chunkSize 时成一块。</li>
 *   <li>相邻块之间保留 overlap 字符，避免句子被切断导致语义丢失。</li>
 *   <li>单块硬上限 maxSize，防止超长段落打爆 embedding token。</li>
 * </ol>
 *
 * <p>返回 {@link Chunk} 列表，每个 Chunk 携带 content / heading / startOffset / endOffset。
 *
 * @author ai-tdc
 * @date 2026-08-17
 */
public final class MarkdownChunker {

    private final int chunkSize;
    private final int overlap;
    private final boolean headingAware;
    private final int maxSize;

    public MarkdownChunker(RagChunkProperties props) {
        this(props.getSize(), props.getOverlap(), props.isHeadingAware(), props.getMaxSize());
    }

    public MarkdownChunker(int chunkSize, int overlap, boolean headingAware, int maxSize) {
        this.chunkSize = Math.max(50, chunkSize);
        this.overlap = Math.max(0, Math.min(overlap, chunkSize / 2));
        this.headingAware = headingAware;
        this.maxSize = Math.max(chunkSize, maxSize);
    }

    /**
     * 把原文切成多个 Chunk。
     *
     * @param text 原文（可为 Markdown 或纯文本）
     * @return 切块列表，已去空块；text 为空时返回空列表
     */
    public List<Chunk> split(String text) {
        List<Chunk> result = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return result;
        }

        if (headingAware) {
            splitByHeadings(text, result);
        } else {
            splitSection(text, "", 0, result);
        }
        return result;
    }

    /**
     * 按 Markdown 标题切段，再对每段调用 splitSection。
     * 标题行本身被并入段首，heading 路径用 " > " 连接。
     */
    private void splitByHeadings(String text, List<Chunk> result) {
        String[] lines = text.split("\n", -1);
        StringBuilder current = new StringBuilder();
        StringBuilder headingPath = new StringBuilder();
        int sectionStart = 0;
        int cursor = 0;

        for (String line : lines) {
            String trimmed = line.trim();
            // 匹配 1-6 级 Markdown 标题
            int level = headingLevel(trimmed);
            if (level > 0) {
                // 收尾上一段
                if (current.length() > 0) {
                    splitSection(current.toString(), headingPath.toString(), sectionStart, result);
                    current.setLength(0);
                }
                // 更新 heading 路径：弹出同级及更深标题，压入当前标题
                String title = trimmed.substring(level).trim();
                updateHeadingPath(headingPath, level, title);
                sectionStart = cursor;
            }
            current.append(line).append('\n');
            cursor += line.length() + 1; // +1 是换行符
        }
        // 收尾最后一段
        if (current.length() > 0) {
            splitSection(current.toString(), headingPath.toString(), sectionStart, result);
        }
    }

    private int headingLevel(String line) {
        if (line == null || line.isEmpty()) return 0;
        int level = 0;
        while (level < line.length() && line.charAt(level) == '#' && level < 6) {
            level++;
        }
        if (level == 0) return 0;
        // 标准 Markdown 标题要求 # 后至少有一个空格
        if (level < line.length() && (line.charAt(level) == ' ' || line.charAt(level) == '\t')) {
            return level;
        }
        return 0;
    }

    private void updateHeadingPath(StringBuilder path, int level, String title) {
        // 按 " > " 切，保留 level-1 个标题
        String[] parts = path.length() == 0 ? new String[0] : path.toString().split(" > ");
        String[] kept = new String[level];
        for (int i = 0; i < level - 1 && i < parts.length; i++) {
            kept[i] = parts[i];
        }
        kept[level - 1] = title;
        path.setLength(0);
        for (int i = 0; i < level; i++) {
            if (kept[i] == null) break;
            if (path.length() > 0) path.append(" > ");
            path.append(kept[i]);
        }
    }

    /**
     * 对一个 section（无标题或单标题段）做切块，带 overlap。
     *
     * <p>表格感知：连续 {@code |} 开头的行视为 Markdown 表格原子块，与普通文本
     * 分段后各自切块——表格不参与句子切分，保证行列结构完整、不与正文混切；
     * 无表格的 section 走原句切分路径，与历史行为一致（零回归）。</p>
     */
    private void splitSection(String section, String heading, int sectionOffset, List<Chunk> result) {
        String trimmed = section.trim();
        if (trimmed.isEmpty()) return;

        List<Segment> segments = splitTableSegments(trimmed);

        // 无表格:保持原有句切分行为
        if (segments.size() == 1 && !segments.get(0).table()) {
            splitSentences(trimmed, heading, sectionOffset, result);
            return;
        }

        // 有表格:表格块与文本块分别切块,偏移按段内位置累加(仅元信息用途,trim 带来毫级偏差可接受)
        int cursor = 0;
        for (Segment segment : segments) {
            if (segment.table()) {
                splitTableBlock(segment.text(), heading, sectionOffset + cursor, result);
            } else {
                splitSentences(segment.text(), heading, sectionOffset + cursor, result);
            }
            cursor += segment.text().length();
        }
    }

    /** section 内部分段：表格块（原子处理）或普通文本块 */
    private record Segment(String text, boolean table) {
    }

    /**
     * 把 section 文本按行分组为分段序列：连续 {@code |} 开头的行归为一个表格块，
     * 其余行归为文本块，保持原文行序。
     */
    private static List<Segment> splitTableSegments(String text) {
        List<Segment> segments = new ArrayList<>();
        List<String> textBuf = new ArrayList<>();
        List<String> tableBuf = new ArrayList<>();
        for (String line : text.split("\n", -1)) {
            if (line.trim().startsWith("|")) {
                // 表格行:先收尾累积中的文本段
                flushSegment(textBuf, segments, false);
                tableBuf.add(line);
            } else {
                // 普通行:先收尾累积中的表格块
                flushSegment(tableBuf, segments, true);
                textBuf.add(line);
            }
        }
        flushSegment(textBuf, segments, false);
        flushSegment(tableBuf, segments, true);
        return segments;
    }

    /** 把缓冲的行收敛为一个分段（全空白段丢弃），buf 清空后复用 */
    private static void flushSegment(List<String> buf, List<Segment> segments, boolean table) {
        if (buf.isEmpty()) {
            return;
        }
        String text = String.join("\n", buf).trim();
        buf.clear();
        if (!text.isEmpty()) {
            segments.add(new Segment(text, table));
        }
    }

    /**
     * 普通文本按句子切分累积（原 splitSection 的句子逻辑，抽出供表格分段复用）。
     */
    private void splitSentences(String text, String heading, int offset, List<Chunk> result) {
        String trimmed = text.trim();
        if (trimmed.isEmpty()) return;

        // 短段直接成一块
        if (trimmed.length() <= chunkSize) {
            result.add(new Chunk(trimmed, heading, offset, offset + trimmed.length()));
            return;
        }

        // 长段按句子切分，累积到 chunkSize
        String[] sentences = trimmed.split("(?<=[。.!?！？\\n])\\s*");
        StringBuilder current = new StringBuilder();
        int currentStart = 0;
        int cursor = 0;

        for (String sentence : sentences) {
            int sentenceLen = sentence.length();

            // 单句超 maxSize：硬切
            if (sentenceLen > maxSize) {
                if (current.length() > 0) {
                    emitChunk(current, heading, offset + currentStart, result);
                    current.setLength(0);
                }
                for (int i = 0; i < sentenceLen; i += chunkSize) {
                    int end = Math.min(i + chunkSize, sentenceLen);
                    result.add(new Chunk(
                        sentence.substring(i, end),
                        heading,
                        offset + cursor + i,
                        offset + cursor + end
                    ));
                }
                cursor += sentenceLen;
                currentStart = cursor;
                continue;
            }

            // 累积到 chunkSize，触发切块
            if (current.length() + sentenceLen > chunkSize && current.length() > 0) {
                emitChunk(current, heading, offset + currentStart, result);
                // overlap：保留尾部 overlap 字符作为下一块的开头
                if (overlap > 0 && current.length() > overlap) {
                    String tail = current.substring(current.length() - overlap);
                    current = new StringBuilder(tail);
                    currentStart = cursor - tail.length();
                } else {
                    current = new StringBuilder();
                    currentStart = cursor;
                }
            }
            current.append(sentence);
            cursor += sentenceLen;
        }
        if (current.length() > 0) {
            emitChunk(current, heading, offset + currentStart, result);
        }
    }

    /**
     * 表格块切块：不超 maxSize 时整块成 chunk（行列结构完整，向量化保留全表上下文）；
     * 超 maxSize 按数据行分片，每片重复"表头行 + 分隔行"，保证每片脱离上下文仍可读。
     */
    private void splitTableBlock(String table, String heading, int offset, List<Chunk> result) {
        String trimmed = table.trim();

        // 短表格整块成块
        if (trimmed.length() <= maxSize) {
            result.add(new Chunk(trimmed, heading, offset, offset + trimmed.length()));
            return;
        }

        String[] lines = trimmed.split("\n", -1);

        // 表头 = 第 1 行 + Markdown 分隔行（形如 | --- | --- |），分片时重复携带
        String header = "";
        int dataStart = 0;
        if (lines.length >= 2 && lines[1].trim().matches("^\\|[\\s:\\-|]+\\|$")) {
            header = lines[0] + "\n" + lines[1] + "\n";
            dataStart = 2;
        }

        StringBuilder current = new StringBuilder(header);
        int currentStart = offset;
        int consumed = 0;

        for (int i = dataStart; i < lines.length; i++) {
            String line = lines[i];

            // 单行超 maxSize：先收尾当前块，再对该行硬切
            if (line.length() > maxSize) {
                if (current.length() > header.length()) {
                    emitChunk(current, heading, currentStart, result);
                }
                int lineStart = offset + consumed;
                consumed += line.length() + 1;
                for (int j = 0; j < line.length(); j += maxSize) {
                    int end = Math.min(j + maxSize, line.length());
                    result.add(new Chunk(line.substring(j, end), heading, lineStart + j, lineStart + end));
                }
                current = new StringBuilder(header);
                currentStart = offset + consumed;
                continue;
            }

            // 累积到 maxSize 触发分片（当前块除表头外已有数据行才切，避免出现纯表头块）
            if (current.length() + line.length() + 1 > maxSize && current.length() > header.length()) {
                emitChunk(current, heading, currentStart, result);
                current = new StringBuilder(header);
                currentStart = offset + consumed;
            }
            current.append(line).append('\n');
            consumed += line.length() + 1;
        }

        if (current.length() > header.length()) {
            emitChunk(current, heading, currentStart, result);
        }
    }

    private void emitChunk(StringBuilder content, String heading, int startOffset, List<Chunk> result) {
        String s = content.toString().trim();
        if (s.isEmpty()) return;
        result.add(new Chunk(s, heading, startOffset, startOffset + s.length()));
    }
}
