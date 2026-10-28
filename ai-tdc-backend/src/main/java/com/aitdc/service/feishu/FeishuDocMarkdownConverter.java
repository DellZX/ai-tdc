package com.aitdc.service.feishu;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Markdown → 飞书 docx 块的轻量解析器（纯函数，无状态）。
 *
 * <p>输入是 AI 按工具参数约定生成的受控 Markdown，只需覆盖常用语法子集：</p>
 * <ul>
 *   <li>标题 {@code # ~ ######} → 飞书 heading1~6</li>
 *   <li>无序 {@code - x}、有序 {@code 1. x}、待办 {@code - [ ] x}</li>
 *   <li>引用 {@code > x}、分割线 {@code ---}、围栏代码块</li>
 *   <li>GFM 表格 {@code | a | b |}（超限自动截取，见 {@link #MAX_TABLE_ROWS}/{@link #MAX_TABLE_COLS}）</li>
 *   <li>行内：{@code **加粗**}、{@code *斜体*}、行内代码、{@code [链接](url)}</li>
 * </ul>
 *
 * <p>兜底规则：无法识别的行按普通段落原样写入，解析过程不抛异常。</p>
 *
 * @author ai-tdc
 * @date 2026-10-27
 */
public final class FeishuDocMarkdownConverter {

    /** 表格最大行数（含表头），超出截取并在文档内提示 */
    public static final int MAX_TABLE_ROWS = 20;
    /** 表格最大列数，超出截取并在文档内提示 */
    public static final int MAX_TABLE_COLS = 8;

    private static final Pattern HEADING = Pattern.compile("(#{1,6})\\s+(.+)");
    private static final Pattern TODO = Pattern.compile("[-*+]\\s+\\[([xX ])]\\s+(.+)");
    private static final Pattern BULLET = Pattern.compile("[-*+]\\s+(.+)");
    private static final Pattern ORDERED = Pattern.compile("\\d{1,3}[.)]\\s+(.+)");
    // 交替顺序即优先级：行内代码 → 加粗 → 斜体 → 链接
    private static final Pattern INLINE = Pattern.compile(
        "`([^`]+)`|\\*\\*(.+?)\\*\\*|\\*([^*\\s][^*]*?)\\*|\\[([^\\]]+)\\]\\(([^)\\s]+)\\)");
    private static final Pattern DIVIDER = Pattern.compile("-{3,}|\\*{3,}|_{3,}");
    private static final Pattern SEPARATOR_CELL = Pattern.compile(":?-{3,}:?");

    private FeishuDocMarkdownConverter() {
    }

    /** 块种类（与飞书块一一对应，由 FeishuService 负责最终 JSON 构造） */
    public enum BlockKind {
        PARAGRAPH, HEADING, BULLET, ORDERED, TODO, QUOTE, CODE, DIVIDER, TABLE
    }

    /** 行内样式片段：一段带样式标记的文本 */
    public record InlineRun(String text, boolean bold, boolean italic, boolean inlineCode, String link) {
    }

    /** 解析产物：一个待写入的块 */
    public static final class DocBlock {
        public final BlockKind kind;
        /** HEADING：1~6 级 */
        public final int headingLevel;
        /** TODO：是否勾选 */
        public final boolean todoDone;
        /** 文本类块的行内片段 */
        public final List<InlineRun> inlines;
        /** CODE：原样代码文本（保留换行） */
        public final String codeText;
        /** TABLE：截取补齐后的行（含表头），每行等长 */
        public final List<List<String>> tableRows;
        /** TABLE：原始总行数 */
        public final int tableTotalRows;
        /** TABLE：原始总列数 */
        public final int tableTotalCols;

        private DocBlock(BlockKind kind, int headingLevel, boolean todoDone, List<InlineRun> inlines,
                         String codeText, List<List<String>> tableRows, int tableTotalRows, int tableTotalCols) {
            this.kind = kind;
            this.headingLevel = headingLevel;
            this.todoDone = todoDone;
            this.inlines = inlines;
            this.codeText = codeText;
            this.tableRows = tableRows;
            this.tableTotalRows = tableTotalRows;
            this.tableTotalCols = tableTotalCols;
        }

        static DocBlock text(BlockKind kind, List<InlineRun> inlines) {
            return new DocBlock(kind, 0, false, inlines, null, null, 0, 0);
        }

        static DocBlock heading(int level, List<InlineRun> inlines) {
            return new DocBlock(BlockKind.HEADING, level, false, inlines, null, null, 0, 0);
        }

        static DocBlock todo(boolean done, List<InlineRun> inlines) {
            return new DocBlock(BlockKind.TODO, 0, done, inlines, null, null, 0, 0);
        }

        static DocBlock code(String text) {
            return new DocBlock(BlockKind.CODE, 0, false, List.of(), text, null, 0, 0);
        }

        static DocBlock divider() {
            return new DocBlock(BlockKind.DIVIDER, 0, false, List.of(), null, null, 0, 0);
        }

        static DocBlock table(List<List<String>> rows, int totalRows, int totalCols) {
            return new DocBlock(BlockKind.TABLE, 0, false, List.of(), null, rows, totalRows, totalCols);
        }

        /** 表格是否发生了截取（行或列超限） */
        public boolean isTableTruncated() {
            return tableRows != null
                && (tableTotalRows > tableRows.size()
                    || tableTotalCols > tableRows.get(0).size());
        }
    }

    /**
     * 解析 Markdown 文本为块列表。
     *
     * @param markdown Markdown 文本（null/空白返回空列表）
     * @return 块列表（按原文顺序）
     */
    public static List<DocBlock> parse(String markdown) {
        List<DocBlock> blocks = new ArrayList<>();
        if (markdown == null || markdown.isBlank()) {
            return blocks;
        }
        String[] lines = markdown.replace("\r\n", "\n").replace("\r", "\n").split("\n", -1);
        int i = 0;
        while (i < lines.length) {
            String trimmed = lines[i].trim();

            if (trimmed.isEmpty()) {
                i++;
                continue;
            }

            // 围栏代码块：``` 开启，收集到闭合行为止（内部不做行内解析）
            if (trimmed.startsWith("```")) {
                StringBuilder code = new StringBuilder();
                i++;
                while (i < lines.length && !lines[i].trim().startsWith("```")) {
                    if (code.length() > 0) {
                        code.append('\n');
                    }
                    code.append(lines[i]);
                    i++;
                }
                i++; // 跳过闭合行（未闭合则越界结束）
                if (code.length() > 0) {
                    blocks.add(DocBlock.code(code.toString()));
                }
                continue;
            }

            // GFM 表格：当前行以 | 开头且下一行是分隔行
            if (trimmed.startsWith("|") && i + 1 < lines.length && isTableSeparator(lines[i + 1])) {
                List<List<String>> rows = new ArrayList<>();
                rows.add(parseTableRow(lines[i]));
                i += 2;
                while (i < lines.length && lines[i].trim().startsWith("|")) {
                    rows.add(parseTableRow(lines[i]));
                    i++;
                }
                blocks.add(limitedTable(rows));
                continue;
            }

            // 分割线（在列表前判断，避免 --- 误入其他分支）
            if (DIVIDER.matcher(trimmed).matches()) {
                blocks.add(DocBlock.divider());
                i++;
                continue;
            }

            Matcher h = HEADING.matcher(trimmed);
            if (h.matches()) {
                blocks.add(DocBlock.heading(h.group(1).length(), parseInline(h.group(2))));
                i++;
                continue;
            }

            Matcher t = TODO.matcher(trimmed);
            if (t.matches()) {
                boolean done = "x".equalsIgnoreCase(t.group(1));
                blocks.add(DocBlock.todo(done, parseInline(t.group(2))));
                i++;
                continue;
            }

            Matcher u = BULLET.matcher(trimmed);
            if (u.matches()) {
                blocks.add(DocBlock.text(BlockKind.BULLET, parseInline(u.group(1))));
                i++;
                continue;
            }

            Matcher o = ORDERED.matcher(trimmed);
            if (o.matches()) {
                blocks.add(DocBlock.text(BlockKind.ORDERED, parseInline(o.group(1))));
                i++;
                continue;
            }

            if (trimmed.startsWith(">")) {
                String content = trimmed.substring(1).replaceFirst("^\\s+", "");
                blocks.add(DocBlock.text(BlockKind.QUOTE, parseInline(content)));
                i++;
                continue;
            }

            blocks.add(DocBlock.text(BlockKind.PARAGRAPH, parseInline(trimmed)));
            i++;
        }
        return blocks;
    }

    /**
     * 行内样式解析：**加粗** / *斜体* / `行内代码` / [链接](url)。
     * 不成对的符号按纯文本保留。
     */
    static List<InlineRun> parseInline(String s) {
        List<InlineRun> runs = new ArrayList<>();
        if (s == null || s.isEmpty()) {
            return runs;
        }
        Matcher m = INLINE.matcher(s);
        int last = 0;
        while (m.find()) {
            if (m.start() > last) {
                runs.add(new InlineRun(s.substring(last, m.start()), false, false, false, null));
            }
            if (m.group(1) != null) {
                runs.add(new InlineRun(m.group(1), false, false, true, null));
            } else if (m.group(2) != null) {
                runs.add(new InlineRun(m.group(2), true, false, false, null));
            } else if (m.group(3) != null) {
                runs.add(new InlineRun(m.group(3), false, true, false, null));
            } else {
                runs.add(new InlineRun(m.group(4), false, false, false, m.group(5)));
            }
            last = m.end();
        }
        if (last < s.length()) {
            runs.add(new InlineRun(s.substring(last), false, false, false, null));
        }
        return runs;
    }

    /** 表格分隔行判断：每个单元格都是 :--- / ---: / :---: / --- 形态 */
    private static boolean isTableSeparator(String line) {
        String t = line.trim();
        if (!t.contains("-")) {
            return false;
        }
        String[] cells = splitCells(t);
        if (cells.length == 0) {
            return false;
        }
        for (String cell : cells) {
            if (!SEPARATOR_CELL.matcher(cell.trim()).matches()) {
                return false;
            }
        }
        return true;
    }

    /** 解析表格行为单元格列表（去掉首尾 |，支持 \| 转义） */
    private static List<String> parseTableRow(String line) {
        List<String> cells = new ArrayList<>();
        for (String cell : splitCells(line.trim())) {
            cells.add(cell.replace("\\|", "|").trim());
        }
        return cells;
    }

    /** 按非转义 | 切分单元格：去掉首尾竖线后切分 */
    private static String[] splitCells(String line) {
        String s = line;
        if (s.startsWith("|")) {
            s = s.substring(1);
        }
        if (s.endsWith("|") && !s.endsWith("\\|")) {
            s = s.substring(0, s.length() - 1);
        }
        if (s.isBlank()) {
            return new String[0];
        }
        return s.split("(?<!\\\\)\\|", -1);
    }

    /** 行列超限截取 + 短行补齐，保证表格每行等长且不超过上限 */
    private static DocBlock limitedTable(List<List<String>> rows) {
        int totalRows = rows.size();
        int totalCols = rows.stream().mapToInt(List::size).max().orElse(0);
        int keepCols = Math.min(totalCols, MAX_TABLE_COLS);

        List<List<String>> limited = totalRows > MAX_TABLE_ROWS
            ? new ArrayList<>(rows.subList(0, MAX_TABLE_ROWS))
            : rows;
        List<List<String>> fixed = new ArrayList<>();
        for (List<String> row : limited) {
            List<String> r = new ArrayList<>(row);
            while (r.size() < keepCols) {
                r.add("");
            }
            fixed.add(r.subList(0, keepCols));
        }
        return DocBlock.table(fixed, totalRows, totalCols);
    }
}
