package com.aitdc.dto;

import java.util.List;

/**
 * Excel 单个 Sheet 的结构化数据（LLM 中间产物）。
 *
 * <p>由 DocumentTools 解析 LLM 产出的 sheets JSON 后组装，
 * 交 {@link com.aitdc.service.document.DocumentRenderService} 渲染为多 Sheet 工作簿。</p>
 *
 * @author ai-tdc
 * @date 2026-09-23
 */
public class ExcelSheetData {

    /** Sheet 名称（可空，空时按"数据N"兜底） */
    private final String sheetName;

    /** 表头（每列标题，不能为空） */
    private final List<String> headers;

    /** 数据行（与表头等宽的二维数组，元素统一按字符串写入） */
    private final List<List<String>> rows;

    public ExcelSheetData(String sheetName, List<String> headers, List<List<String>> rows) {
        this.sheetName = sheetName;
        this.headers = headers;
        this.rows = rows;
    }

    public String getSheetName() {
        return sheetName;
    }

    public List<String> getHeaders() {
        return headers;
    }

    public List<List<String>> getRows() {
        return rows;
    }

    @Override
    public String toString() {
        return "ExcelSheetData{sheetName=" + sheetName
                + ", headers=" + headers.size() + "列"
                + ", rows=" + (rows == null ? 0 : rows.size()) + "行}";
    }
}
