package com.aitdc.service.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.util.List;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.aitdc.config.DocumentProperties;
import com.aitdc.dto.ExcelSheetData;

/**
 * DocumentRenderService Excel 多 Sheet 渲染测试。
 *
 * @author ai-tdc
 * @date 2026-09-23
 */
class DocumentRenderServiceTest {

    private final DocumentRenderService service = new DocumentRenderService(new DocumentProperties());

    @Test
    @DisplayName("多 Sheet 渲染:两个 Sheet 各自表头与数据正确写入")
    void shouldRenderMultipleSheets() throws Exception {
        List<ExcelSheetData> sheets = List.of(
            new ExcelSheetData("播放量", List.of("歌曲", "播放量"), List.of(List.of("晴天", "1亿"))),
            new ExcelSheetData("收益", List.of("项目", "金额"), List.of(List.of("票房", "500万"))));

        byte[] bytes = service.renderXlsx(sheets);

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            assertThat(workbook.getNumberOfSheets()).isEqualTo(2);
            assertThat(workbook.getSheetName(0)).isEqualTo("播放量");
            assertThat(workbook.getSheetName(1)).isEqualTo("收益");

            Row headerRow = workbook.getSheetAt(0).getRow(0);
            assertThat(headerRow.getCell(0).getStringCellValue()).isEqualTo("歌曲");
            Row dataRow = workbook.getSheetAt(0).getRow(1);
            assertThat(dataRow.getCell(1).getStringCellValue()).isEqualTo("1亿");
        }
    }

    @Test
    @DisplayName("Sheet 名重复时自动追加序号去重")
    void shouldDeduplicateSheetNames() throws Exception {
        List<ExcelSheetData> sheets = List.of(
            new ExcelSheetData("数据", List.of("A"), List.of()),
            new ExcelSheetData("数据", List.of("B"), List.of()));

        byte[] bytes = service.renderXlsx(sheets);

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            assertThat(workbook.getSheetName(0)).isEqualTo("数据");
            assertThat(workbook.getSheetName(1)).isEqualTo("数据(2)");
        }
    }

    @Test
    @DisplayName("空 sheets 或缺表头时拒绝渲染")
    void shouldRejectInvalidSheets() {
        assertThatThrownBy(() -> service.renderXlsx(List.of()))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("至少需要一个 Sheet");

        assertThatThrownBy(() -> service.renderXlsx(
                List.of(new ExcelSheetData("数据", List.of(), List.of()))))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("表头不能为空");
    }
}
