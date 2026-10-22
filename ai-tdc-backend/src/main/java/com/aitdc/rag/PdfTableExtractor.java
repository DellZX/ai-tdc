package com.aitdc.rag;

import java.awt.geom.Point2D;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import javax.imageio.ImageIO;

import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

/**
 * PDF 有格线表格提取器：格线检测 → 单元格文本归属 → Markdown 表格 → 混排页文本重组。
 *
 * <p>技术选型说明：原方案拟用 tabula-java，但它只兼容 PDFBox 2.x（与项目 3.0.3 同包名冲突，
 * 且 3.x 已移除其依赖的 PDDocument.load API），故基于 PDFBox 3 自研。原理：
 * <ol>
 *   <li>用 {@link LineCollector}（PDFGraphicsStreamEngine）收集页面路径线段：
 *       stroked 路径段 + 细填充矩形（Word 导出 PDF 的两种常见格线画法），坐标为
 *       CTM 变换后的用户空间（与 TextPosition 的 getX/getY 同一坐标系，y 轴向上）；</li>
 *   <li>横向/纵向线段端点聚类成网格边界，按"四边齐全"判定实体格，4 邻接连通分量
 *       聚成表格（同页多张表互不粘连），分量需满足 ≥2 行 × ≥2 列、≥4 个实体格、
 *       宽高 ≥ {@value #MIN_GRID_DIM}pt，过滤复选框/装饰框；</li>
 *   <li>用 {@link PositionCollector} 收集页面全部文字位置，按坐标落进单元格；
 *       合并单元格（缺边格）按"向下/向右填充"补值；</li>
 *   <li>{@link #assembleMixedPageText} 把表格 bbox 内的散行文字剔除后重建页面文本，
 *       避免"同一份数据出现两遍"稀释 embedding，表格 Markdown 按页面位置插回。</li>
 * </ol></p>
 *
 * @author ai-tdc
 * @date 2026-10-21
 */
public final class PdfTableExtractor {

    /** 格线最短长度(pt)：过滤复选框、小图形边框 */
    private static final float MIN_SEGMENT_LEN = 15f;

    /** 线段端点聚类容差(pt)与边框匹配容差(pt) */
    private static final float CLUSTER_TOL = 3f;

    /** 细矩形视为格线的厚度上限(pt)：Word 部分导出器用细填充矩形画格线 */
    private static final float THIN_RECT = 2.5f;

    /** 单元格边框覆盖率阈值：线段需覆盖边长的 80% 才算完整边框（容忍线段分片绘制） */
    private static final float EDGE_COVER = 0.8f;

    /** 表格最小宽/高(pt)：过滤装饰性小方框 */
    private static final float MIN_GRID_DIM = 30f;

    /** 文本行分组容差(pt)：同一行文字 baseline 波动范围 */
    private static final float LINE_TOL = 3f;

    private PdfTableExtractor() {
    }

    /**
     * 检测出的表格：bbox（用户空间，y 向上）+ 已渲染的 Markdown 文本。
     */
    public record PdfTable(double minX, double minY, double maxX, double maxY, String markdown) {
    }

    /**
     * 提取单页内全部有格线表格（按页面位置从上到下排序）。无表格返回空列表。
     */
    public static List<PdfTable> extractTables(PDPage page) throws IOException {
        LineCollector collector = new LineCollector(page);
        collector.processPage(page);
        List<Grid> grids = detectGrids(collector.hLines, collector.vLines);
        if (grids.isEmpty()) {
            return List.of();
        }
        List<Pos> positions = collectPositions(page);
        List<PdfTable> tables = new ArrayList<>(grids.size());
        for (Grid grid : grids) {
            tables.add(new PdfTable(grid.minX, grid.minY, grid.maxX, grid.maxY, grid.toMarkdown(positions)));
        }
        // 从上到下排序(y 向上, maxY 越大越靠页面上方)
        tables.sort(Comparator.comparingDouble(PdfTable::maxY).reversed());
        return tables;
    }

    /**
     * 有表格的页面文本重组：剔除表格 bbox 内散行 → 重建非表格文本 → 表格 Markdown 按 y 序插回。
     *
     * @param page   页面
     * @param tables 该页检测出的表格（{@link #extractTables} 的返回值）
     * @return 重组后的页面文本（正文行 + Markdown 表格）
     */
    public static String assembleMixedPageText(PDPage page, List<PdfTable> tables) throws IOException {
        List<Pos> positions = collectPositions(page);
        // 剔除落在任一表格 bbox 内的文字（以 baseline 为纵向判定点，字宽中点为横向判定点）
        List<Pos> outside = new ArrayList<>(positions.size());
        for (Pos p : positions) {
            double cx = p.x() + p.w() / 2.0;
            boolean inside = false;
            for (PdfTable t : tables) {
                if (cx >= t.minX() - LINE_TOL && cx <= t.maxX() + LINE_TOL
                        && p.y() >= t.minY() - LINE_TOL && p.y() <= t.maxY() + LINE_TOL) {
                    inside = true;
                    break;
                }
            }
            if (!inside) {
                outside.add(p);
            }
        }
        // 组装块序列:文本行与表格按页面位置(y 向上)从上到下排列
        List<Block> blocks = new ArrayList<>();
        for (TextLine line : rebuildLines(outside)) {
            blocks.add(new Block(line.y(), line.text()));
        }
        for (PdfTable t : tables) {
            blocks.add(new Block(t.maxY(), t.markdown()));
        }
        blocks.sort(Comparator.comparingDouble(Block::y).reversed());
        StringBuilder sb = new StringBuilder();
        for (Block block : blocks) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(block.text());
        }
        return sb.toString();
    }

    /**
     * 无格线表格兜底启发式：判断一组文本行是否"疑似无线表格"（短行密集）。
     * 触发条件：非空行 ≥ 8 行、平均行长 ≤ 30 字符、且 ≤ 15 字符的短行 ≥ 5 行。
     * 误报（如歌词/清单）由配置开关默认关闭 + 单文档页数上限兜底。
     */
    public static boolean looksLikeBorderlessTable(String pageText) {
        if (pageText == null || pageText.isBlank()) {
            return false;
        }
        int nonBlank = 0;
        int shortLines = 0;
        int totalLen = 0;
        for (String line : pageText.split("\n")) {
            String t = line.trim();
            if (t.isEmpty()) {
                continue;
            }
            nonBlank++;
            totalLen += t.length();
            if (t.length() <= 15) {
                shortLines++;
            }
        }
        if (nonBlank < 8 || shortLines < 5) {
            return false;
        }
        return (double) totalLen / nonBlank <= 30;
    }

    // ======================== 网格检测 ========================

    /** 横向线段：y 为线段纵坐标，x1/x2 为左右端点 */
    private record HLine(double y, double x1, double x2) {
    }

    /** 纵向线段：x 为线段横坐标，y1/y2 为上下端点 */
    private record VLine(double x, double y1, double y2) {
    }

    /** 一张检测出的表格网格：列边界 xs、行边界 ys（均升序）、原始线段（用于合并单元格判定） */
    private record Grid(double[] xs, double[] ys, double minX, double minY, double maxX, double maxY,
                        List<HLine> hLines, List<VLine> vLines) {

        /**
         * 网格 → Markdown 表格：文字按坐标落入单元格（视觉第 0 行为表头），
         * 合并单元格（缺边的空格）按"向下/向右填充"补值，保证数据不丢。
         */
        String toMarkdown(List<Pos> positions) {
            int rows = ys.length - 1;
            int cols = xs.length - 1;
            List<List<List<Pos>>> cells = new ArrayList<>(rows);
            for (int r = 0; r < rows; r++) {
                List<List<Pos>> row = new ArrayList<>(cols);
                for (int c = 0; c < cols; c++) {
                    row.add(new ArrayList<>());
                }
                cells.add(row);
            }
            // 文字归属:baseline 落在哪个格子里就归哪个格
            for (Pos p : positions) {
                double cx = p.x() + p.w() / 2.0;
                if (cx < xs[0] || cx > xs[cols]) {
                    continue;
                }
                int c = bandIndexOf(xs, cx);
                if (c < 0 || p.y() < ys[0] || p.y() > ys[rows]) {
                    continue;
                }
                int band = bandIndexOf(ys, p.y());
                if (band < 0) {
                    continue;
                }
                // 视觉行 0 = 页面最上方 = y 带最高段
                cells.get(rows - 1 - band).get(c).add(p);
            }

            // 合并单元格填充:空格优先取左邻(中间无竖线),其次取上邻(中间无横线)
            for (int r = 0; r < rows; r++) {
                for (int c = 0; c < cols; c++) {
                    if (!cells.get(r).get(c).isEmpty()) {
                        continue;
                    }
                    double yLow = ys[rows - 1 - r];
                    double yHigh = ys[rows - r];
                    if (c > 0 && !hasVLine(vLines, xs[c], yLow, yHigh)) {
                        cells.get(r).get(c).addAll(cells.get(r).get(c - 1));
                    } else if (r > 0 && !hasHLine(hLines, ys[rows - r], xs[c], xs[c + 1])) {
                        cells.get(r).get(c).addAll(cells.get(r - 1).get(c));
                    }
                }
            }

            // 渲染 Markdown:首行为表头 + 分隔行
            StringBuilder sb = new StringBuilder();
            for (int r = 0; r < rows; r++) {
                sb.append("|");
                for (int c = 0; c < cols; c++) {
                    sb.append(' ').append(joinPositions(cells.get(r).get(c))).append(" |");
                }
                sb.append('\n');
                if (r == 0) {
                    sb.append("|");
                    for (int c = 0; c < cols; c++) {
                        sb.append(" --- |");
                    }
                    sb.append('\n');
                }
            }
            return sb.toString();
        }
    }

    private static List<Grid> detectGrids(List<HLine> hLines, List<VLine> vLines) {
        if (hLines.size() < 3 || vLines.size() < 3) {
            return List.of();
        }
        List<Double> xs = clusterValues(vLines.stream().map(VLine::x).toList());
        List<Double> ys = clusterValues(hLines.stream().map(HLine::y).toList());
        int cols = xs.size() - 1;
        int rows = ys.size() - 1;
        if (cols < 2 || rows < 2) {
            return List.of();
        }

        // present:至少上下取一 + 左右取一;solid:四边齐全(合并单元格的中间格不 solid 但 present)
        boolean[][] present = new boolean[rows][cols];
        boolean[][] solid = new boolean[rows][cols];
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                double xL = xs.get(c);
                double xR = xs.get(c + 1);
                double yB = ys.get(r);
                double yT = ys.get(r + 1);
                boolean top = hasHLine(hLines, yT, xL, xR);
                boolean bottom = hasHLine(hLines, yB, xL, xR);
                boolean left = hasVLine(vLines, xL, yB, yT);
                boolean right = hasVLine(vLines, xR, yB, yT);
                present[r][c] = (top || bottom) && (left || right);
                solid[r][c] = top && bottom && left && right;
            }
        }

        // 4 邻接连通分量:每个分量是一张表,避免同页多张表被 bbox 合并出幽灵网格
        boolean[][] visited = new boolean[rows][cols];
        List<Grid> grids = new ArrayList<>();
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                if (!present[r][c] || visited[r][c]) {
                    continue;
                }
                List<int[]> comp = new ArrayList<>();
                collectComponent(present, visited, r, c, comp);
                appendGridIfValid(grids, comp, solid, xs, ys, hLines, vLines);
            }
        }
        return grids;
    }

    /** BFS 收集与 (r,c) 4 邻接连通的 present 格 */
    private static void collectComponent(boolean[][] present, boolean[][] visited,
                                         int startR, int startC, List<int[]> comp) {
        List<int[]> queue = new ArrayList<>();
        queue.add(new int[]{startR, startC});
        visited[startR][startC] = true;
        while (!queue.isEmpty()) {
            int[] cell = queue.remove(queue.size() - 1);
            comp.add(cell);
            int r = cell[0];
            int c = cell[1];
            int[][] neighbors = {{r - 1, c}, {r + 1, c}, {r, c - 1}, {r, c + 1}};
            for (int[] n : neighbors) {
                int nr = n[0];
                int nc = n[1];
                if (nr < 0 || nr >= present.length || nc < 0 || nc >= present[0].length) {
                    continue;
                }
                if (present[nr][nc] && !visited[nr][nc]) {
                    visited[nr][nc] = true;
                    queue.add(new int[]{nr, nc});
                }
            }
        }
    }

    /** 分量校验（行列数/实体格数/最小尺寸）并构建网格 */
    private static void appendGridIfValid(List<Grid> grids, List<int[]> comp, boolean[][] solid,
                                          List<Double> xs, List<Double> ys,
                                          List<HLine> hLines, List<VLine> vLines) {
        int rMin = Integer.MAX_VALUE;
        int rMax = Integer.MIN_VALUE;
        int cMin = Integer.MAX_VALUE;
        int cMax = Integer.MIN_VALUE;
        int solidCount = 0;
        for (int[] cell : comp) {
            rMin = Math.min(rMin, cell[0]);
            rMax = Math.max(rMax, cell[0]);
            cMin = Math.min(cMin, cell[1]);
            cMax = Math.max(cMax, cell[1]);
            if (solid[cell[0]][cell[1]]) {
                solidCount++;
            }
        }
        if (rMax - rMin < 1 || cMax - cMin < 1 || solidCount < 4) {
            return;
        }
        double minX = xs.get(cMin);
        double maxX = xs.get(cMax + 1);
        double minY = ys.get(rMin);
        double maxY = ys.get(rMax + 1);
        if (maxX - minX < MIN_GRID_DIM || maxY - minY < MIN_GRID_DIM) {
            return;
        }
        double[] xsArr = new double[cMax + 2 - cMin];
        for (int i = 0; i < xsArr.length; i++) {
            xsArr[i] = xs.get(cMin + i);
        }
        double[] ysArr = new double[rMax + 2 - rMin];
        for (int i = 0; i < ysArr.length; i++) {
            ysArr[i] = ys.get(rMin + i);
        }
        grids.add(new Grid(xsArr, ysArr, minX, minY, maxX, maxY, hLines, vLines));
    }

    /** 把线段端点值按容差聚类成网格边界候选值（升序，代表值取组内均值；以组起点为锚防无限链式吸附） */
    private static List<Double> clusterValues(List<Double> raw) {
        List<Double> sorted = new ArrayList<>(raw);
        sorted.sort(Double::compare);
        List<Double> out = new ArrayList<>();
        double sum = 0;
        double anchor = 0;
        int count = 0;
        for (double v : sorted) {
            if (count == 0) {
                anchor = v;
            }
            if (v - anchor > CLUSTER_TOL) {
                out.add(sum / count);
                sum = 0;
                count = 0;
                anchor = v;
            }
            sum += v;
            count++;
        }
        if (count > 0) {
            out.add(sum / count);
        }
        return out;
    }

    /** 是否存在覆盖 [x1,x2] 达 80% 的横线（y 容差内） */
    private static boolean hasHLine(List<HLine> lines, double y, double x1, double x2) {
        double need = (x2 - x1) * EDGE_COVER;
        for (HLine l : lines) {
            if (Math.abs(l.y() - y) > CLUSTER_TOL) {
                continue;
            }
            if (Math.min(l.x2(), x2) - Math.max(l.x1(), x1) >= need) {
                return true;
            }
        }
        return false;
    }

    /** 是否存在覆盖 [y1,y2] 达 80% 的竖线（x 容差内） */
    private static boolean hasVLine(List<VLine> lines, double x, double y1, double y2) {
        double need = (y2 - y1) * EDGE_COVER;
        for (VLine l : lines) {
            if (Math.abs(l.x() - x) > CLUSTER_TOL) {
                continue;
            }
            if (Math.min(l.y2(), y2) - Math.max(l.y1(), y1) >= need) {
                return true;
            }
        }
        return false;
    }

    /** 值在升序边界数组中的带序号:[b[i], b[i+1]) → i；越界返回 -1 */
    private static int bandIndexOf(double[] bounds, double value) {
        for (int i = 0; i < bounds.length - 1; i++) {
            if (value >= bounds[i] && value < bounds[i + 1]) {
                return i;
            }
        }
        return -1;
    }

    /** 格内文字拼接：按 y 降序 + x 升序排（多行单元格用空格连接），字间横向间隙超 1pt 补空格 */
    private static String joinPositions(List<Pos> list) {
        if (list.isEmpty()) {
            return "";
        }
        List<Pos> sorted = new ArrayList<>(list);
        sorted.sort(Comparator.comparingDouble(Pos::y).reversed().thenComparingDouble(Pos::x));
        StringBuilder sb = new StringBuilder();
        double prevEnd = Double.NaN;
        double prevY = Double.NaN;
        for (Pos p : sorted) {
            boolean newLine = !Double.isNaN(prevY) && prevY - p.y() > LINE_TOL;
            if (sb.length() > 0 && (newLine || p.x() - prevEnd > 1.0f)) {
                sb.append(' ');
            }
            sb.append(p.unicode());
            prevEnd = p.x() + p.w();
            prevY = p.y();
        }
        // 单元格内竖线转义,避免破坏 Markdown 表格结构
        return sb.toString().replace("|", "\\|").trim();
    }

    // ======================== 文本行重建 ========================

    /** 重建后的文本行：y 为行内首个文字 baseline（用户空间），text 为行文本 */
    private record TextLine(double y, String text) {
    }

    private record Block(double y, String text) {
    }

    /**
     * 把散落的文字位置重建成文本行：按 y 聚行（容差 {@value #LINE_TOL}pt）、行内按 x 排序、
     * 横向间隙超 1pt 补空格（表格区文字已剔除，这里只处理表格外的正文）。
     */
    private static List<TextLine> rebuildLines(List<Pos> positions) {
        List<Pos> sorted = new ArrayList<>(positions);
        sorted.sort(Comparator.comparingDouble(Pos::y).reversed().thenComparingDouble(Pos::x));
        List<TextLine> lines = new ArrayList<>();
        List<Pos> current = new ArrayList<>();
        double refY = Double.NaN;
        for (Pos p : sorted) {
            if (!Double.isNaN(refY) && refY - p.y() > LINE_TOL) {
                lines.add(buildLine(refY, current));
                current = new ArrayList<>();
                refY = p.y();
            } else if (Double.isNaN(refY)) {
                refY = p.y();
            }
            current.add(p);
        }
        if (!current.isEmpty()) {
            lines.add(buildLine(refY, current));
        }
        return lines;
    }

    private static TextLine buildLine(double y, List<Pos> positions) {
        List<Pos> sorted = new ArrayList<>(positions);
        sorted.sort(Comparator.comparingDouble(Pos::x));
        StringBuilder sb = new StringBuilder();
        double prevEnd = Double.NaN;
        for (Pos p : sorted) {
            if (sb.length() > 0 && p.x() - prevEnd > 1.0f) {
                sb.append(' ');
            }
            sb.append(p.unicode());
            prevEnd = p.x() + p.w();
        }
        return new TextLine(y, sb.toString().trim());
    }

    // ======================== PDF 内容流收集器 ========================

    /** 页面文字位置快照（用户空间，y 向上；y 为 baseline） */
    private record Pos(float x, float y, float w, float h, String unicode) {
    }

    /** 用 PDFTextStripper 收集页面全部 TextPosition（只取坐标与字符，不组织文本） */
    private static List<Pos> collectPositions(PDPage page) throws IOException {
        PositionCollector collector = new PositionCollector();
        collector.processPage(page);
        return collector.positions;
    }

    private static final class PositionCollector extends PDFTextStripper {
        private final List<Pos> positions = new ArrayList<>();

        /**
         * TextPosition.getY() 返回"距页面顶部"的 top-down 坐标（实测 = pageHeight - 用户空间 y），
         * 与 PDFGraphicsStreamEngine 线段的 bottom-up 用户空间坐标方向相反；
         * 记录页高用于翻回统一坐标系。
         */
        private float pageHeight;

        private PositionCollector() throws IOException {
            setSortByPosition(true);
            // writeString 回调由 writePage() 触发，而 writePage 会写内部 output Writer；
            // 直接调 processPage 时 output 为 null 会 NPE，这里挂一个丢弃型 Writer 兜底
            this.output = new java.io.StringWriter();
        }

        @Override
        public void processPage(PDPage page) throws IOException {
            this.pageHeight = page.getMediaBox().getHeight();
            super.processPage(page);
        }

        @Override
        protected void writeString(String text, List<TextPosition> textPositions) {
            for (TextPosition tp : textPositions) {
                String unicode = tp.getUnicode();
                if (unicode == null || unicode.isEmpty()) {
                    continue;
                }
                // y 翻转：top-down → bottom-up 用户空间，与格线坐标对齐（getX 无需翻转）
                positions.add(new Pos(tp.getX(), pageHeight - tp.getY(),
                        tp.getWidth(), tp.getHeight(), unicode));
            }
        }
    }

    /**
     * 页面路径线段收集器：stroked 子路径逐段展开 + 细填充矩形直取，
     * 只保留横向/纵向且长度达标的线段作为格线候选。坐标为 CTM 变换后的用户空间。
     */
    private static final class LineCollector extends PDFGraphicsStreamEngine {
        private final List<HLine> hLines = new ArrayList<>();
        private final List<VLine> vLines = new ArrayList<>();
        /** 当前路径的子路径集合（stroke/fill 消费后清空） */
        private final List<Subpath> subpaths = new ArrayList<>();
        private Subpath current;

        private LineCollector(PDPage page) {
            super(page);
        }

        /** 一条子路径：点序列 + 是否闭合 */
        private static final class Subpath {
            final List<Point2D> points = new ArrayList<>();
            boolean closed;
        }

        @Override
        public void appendRectangle(Point2D p0, Point2D p1, Point2D p2, Point2D p3) {
            // 矩形作为新闭合子路径加入（stroke 时按四边展开为线段）
            current = new Subpath();
            current.closed = true;
            subpaths.add(current);
            current.points.add(p0);
            current.points.add(p1);
            current.points.add(p2);
            current.points.add(p3);
            // 细矩形本身就是格线（Word 导出 PDF 常用细填充矩形画表格线）,直接收集
            double w = p0.distance(p1);
            double h = p1.distance(p2);
            if (w <= THIN_RECT && h >= MIN_SEGMENT_LEN) {
                addVLine((p0.getX() + p1.getX()) / 2, Math.min(p0.getY(), p3.getY()), Math.max(p0.getY(), p3.getY()));
            } else if (h <= THIN_RECT && w >= MIN_SEGMENT_LEN) {
                addHLine((p0.getY() + p1.getY()) / 2, Math.min(p0.getX(), p1.getX()), Math.max(p0.getX(), p1.getX()));
            }
        }

        @Override
        public void moveTo(float x, float y) {
            current = new Subpath();
            subpaths.add(current);
            current.points.add(new Point2D.Float(x, y));
        }

        @Override
        public void lineTo(float x, float y) {
            if (current == null) {
                current = new Subpath();
                subpaths.add(current);
            }
            current.points.add(new Point2D.Float(x, y));
        }

        @Override
        public void curveTo(float x1, float y1, float x2, float y2, float x3, float y3) {
            // 曲线不作为格线,但保留终点参与路径闭合判定
            lineTo(x3, y3);
        }

        @Override
        public Point2D getCurrentPoint() {
            if (current != null && !current.points.isEmpty()) {
                return current.points.get(current.points.size() - 1);
            }
            return new Point2D.Float();
        }

        @Override
        public void closePath() {
            if (current != null) {
                current.closed = true;
            }
        }

        @Override
        public void endPath() {
            subpaths.clear();
            current = null;
        }

        @Override
        public void strokePath() {
            emitSubpathSegments();
            subpaths.clear();
            current = null;
        }

        @Override
        public void fillPath(int windingRule) {
            // 填充矩形的细边已在 appendRectangle 收集,这里只清空路径
            subpaths.clear();
            current = null;
        }

        @Override
        public void fillAndStrokePath(int windingRule) {
            emitSubpathSegments();
            subpaths.clear();
            current = null;
        }

        @Override
        public void clip(int windingRule) {
            // 裁剪路径不是格线,消费掉当前路径
            subpaths.clear();
            current = null;
        }

        @Override
        public void drawImage(PDImage pdImage) {
            // 图片由 PdfTextExtractor 走资源遍历收集,这里忽略
        }

        @Override
        public void shadingFill(COSName shadingName) {
            // 渐变填充与格线无关,忽略
        }

        /** 把当前全部子路径按相邻点对展开为线段（闭合子路径补首尾段） */
        private void emitSubpathSegments() {
            for (Subpath sp : subpaths) {
                for (int i = 1; i < sp.points.size(); i++) {
                    addSegment(sp.points.get(i - 1), sp.points.get(i));
                }
                if (sp.closed && sp.points.size() > 2) {
                    addSegment(sp.points.get(sp.points.size() - 1), sp.points.get(0));
                }
            }
        }

        private void addSegment(Point2D a, Point2D b) {
            double dx = Math.abs(a.getX() - b.getX());
            double dy = Math.abs(a.getY() - b.getY());
            if (dy <= 1 && dx >= MIN_SEGMENT_LEN) {
                addHLine((a.getY() + b.getY()) / 2, Math.min(a.getX(), b.getX()), Math.max(a.getX(), b.getX()));
            } else if (dx <= 1 && dy >= MIN_SEGMENT_LEN) {
                addVLine((a.getX() + b.getX()) / 2, Math.min(a.getY(), b.getY()), Math.max(a.getY(), b.getY()));
            }
        }

        private void addHLine(double y, double x1, double x2) {
            hLines.add(new HLine(y, x1, x2));
        }

        private void addVLine(double x, double y1, double y2) {
            vLines.add(new VLine(x, y1, y2));
        }
    }

    // ======================== 页面渲染(VLM 兜底用) ========================

    /**
     * 把指定页渲染成 PNG 字节（2 倍缩放），供 VLM 兜底转写；渲染失败返回 null。
     */
    public static byte[] renderPagePng(PDDocument document, int pageIndexZeroBased) {
        try {
            PDFRenderer renderer = new PDFRenderer(document);
            return toPng(renderer.renderImage(pageIndexZeroBased, 2f));
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] toPng(java.awt.image.BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
