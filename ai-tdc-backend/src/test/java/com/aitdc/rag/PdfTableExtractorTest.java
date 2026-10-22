package com.aitdc.rag;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * PdfTableExtractor 单测：用 PDFBox 合成带格线表格的 PDF，
 * 验证表格 Markdown 提取、单元格归属、混排页散行剔除、无线表格启发式判定。
 *
 * @author ai-tdc
 * @date 2026-10-21
 */
class PdfTableExtractorTest {

    /** 表格列边界（pt） */
    private static final float[] XS = {100, 200, 300, 400};

    /** 表格行边界（pt，y 向上） */
    private static final float[] YS = {600, 634, 667, 700};

    /** PDFBox 3.x 标准字体（HELVETICA 静态常量已移除，需经 Standard14Fonts 构造） */
    private static final PDFont HELVETICA = new PDType1Font(Standard14Fonts.FontName.HELVETICA);

    /**
     * 合成单页 PDF：A4 页面，上方一行标题，中部 3x3 格线表格（表头 + 2 数据行），
     * 下方一行结尾文字。文字与格线均为标准 PDF 指令绘制。
     */
    private PDDocument buildSyntheticPdf() throws Exception {
        PDDocument doc = new PDDocument();
        PDPage page = new PDPage(PDRectangle.A4);
        doc.addPage(page);
        try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
            // 标题（表格上方）
            text(cs, "Quarterly Sales Report", 100, 760);
            // 表格格线：4 条横线 + 4 条纵线，一次 stroke
            for (float y : YS) {
                cs.moveTo(XS[0], y);
                cs.lineTo(XS[3], y);
            }
            for (float x : XS) {
                cs.moveTo(x, YS[0]);
                cs.lineTo(x, YS[3]);
            }
            cs.stroke();
            // 单元格文字（baseline 取行带中部，避免贴边进入容差区间）
            text(cs, "Name", 110, 685);
            text(cs, "Qty", 210, 685);
            text(cs, "Price", 310, 685);
            text(cs, "Album A", 110, 652);
            text(cs, "3", 210, 652);
            text(cs, "10.5", 310, 652);
            text(cs, "Album B", 110, 618);
            text(cs, "5", 210, 618);
            text(cs, "2.0", 310, 618);
            // 结尾文字（表格下方）
            text(cs, "End of report", 100, 560);
        }
        return doc;
    }

    /** 在指定坐标（用户空间，y 向上）绘制一行 Helvetica 文字 */
    private void text(PDPageContentStream cs, String value, float x, float y) throws Exception {
        cs.beginText();
        cs.setFont(HELVETICA, 10);
        cs.newLineAtOffset(x, y);
        cs.showText(value);
        cs.endText();
    }

    /** 合成 PDF 序列化为字节，供 Loader 重新加载（模拟上传解析链路） */
    private byte[] toBytes(PDDocument doc) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc.save(out);
        doc.close();
        return out.toByteArray();
    }

    @Test
    @DisplayName("格线表格提取为 Markdown，单元格归属正确")
    void shouldExtractTableMarkdown() throws Exception {
        try (PDDocument doc = Loader.loadPDF(toBytes(buildSyntheticPdf()))) {
            List<PdfTableExtractor.PdfTable> tables = PdfTableExtractor.extractTables(doc.getPage(0));
            assertEquals(1, tables.size());
            String md = tables.get(0).markdown();
            assertTrue(md.contains("| Name | Qty | Price |"), md);
            assertTrue(md.contains("| --- | --- | --- |"), md);
            assertTrue(md.contains("| Album A | 3 | 10.5 |"), md);
            assertTrue(md.contains("| Album B | 5 | 2.0 |"), md);
        }
    }

    @Test
    @DisplayName("混排页重组：表格区散行剔除，上下文文字保留，单元格不重复")
    void shouldAssembleMixedPageTextWithoutDuplicateCells() throws Exception {
        try (PDDocument doc = Loader.loadPDF(toBytes(buildSyntheticPdf()))) {
            PDPage page = doc.getPage(0);
            List<PdfTableExtractor.PdfTable> tables = PdfTableExtractor.extractTables(page);
            String text = PdfTableExtractor.assembleMixedPageText(page, tables);

            assertTrue(text.contains("Quarterly Sales Report"));
            assertTrue(text.contains("End of report"));
            assertTrue(text.contains("| Album A | 3 | 10.5 |"));
            // 表格 bbox 内散行已剔除：单元格文字不允许在表格外重复出现
            int occurrences = text.split("Album A", -1).length - 1;
            assertEquals(1, occurrences, "表格内容重复出现:\n" + text);
        }
    }

    @Test
    @DisplayName("extract 全链路：页面文本同时含上下文与表格 Markdown")
    void shouldExtractFullTextWithTable() throws Exception {
        String text = PdfTextExtractor.extract(new ByteArrayInputStream(toBytes(buildSyntheticPdf())));
        assertTrue(text.contains("Quarterly Sales Report"));
        assertTrue(text.contains("| Name | Qty | Price |"));
        assertTrue(text.contains("End of report"));
    }

    @Test
    @DisplayName("无线表格启发式：短行密集页命中，正常段落不命中")
    void shouldDetectBorderlessTableLikeText() {
        StringBuilder dense = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            dense.append("张三 音乐部\n");
        }
        assertTrue(PdfTableExtractor.looksLikeBorderlessTable(dense.toString()));
        assertFalse(PdfTableExtractor.looksLikeBorderlessTable(
                "这是一段很长的正常段落文字，句子完整且行长不一，包含足够多的内容用来通过启发式判定，不会触发无线表格兜底逻辑。"));
        assertFalse(PdfTableExtractor.looksLikeBorderlessTable(null));
        assertFalse(PdfTableExtractor.looksLikeBorderlessTable(""));
    }
}
