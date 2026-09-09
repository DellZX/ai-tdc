package com.aitdc.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * AI 文档生成配置。
 *
 * <p>对应配置前缀 {@code ai.tdc.document}，管理 PDF 中文字体路径、
 * 内容大小上限、附件保留天数等参数。文件本体存储在 FastDFS
 * （tracker 配置 {@code fdfs.tracker-list}，与 center-data 共用集群）。</p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Component
@ConfigurationProperties(prefix = "ai.tdc.document")
public class DocumentProperties {

    /**
     * PDF 中文字体文件路径（.ttf/.otf）。
     * 留空时按操作系统自动探测（Windows: simhei.ttf 等，Linux: Noto/文泉驿）；
     * 探测失败则 PDF 生成返回友好错误，Word/Excel 不受影响。
     */
    private String pdfFontPath;

    /** 单次生成的 Markdown 内容最大字符数，超过直接拒绝（防模型输出打爆内存）。 */
    private int maxContentChars = 200_000;

    /** 附件保留天数：超期后由定时任务删除 FastDFS 文件并逻辑删除记录。 */
    private int retentionDays = 30;

    public String getPdfFontPath() {
        return pdfFontPath;
    }

    public void setPdfFontPath(String pdfFontPath) {
        this.pdfFontPath = pdfFontPath;
    }

    public int getMaxContentChars() {
        return maxContentChars;
    }

    public void setMaxContentChars(int maxContentChars) {
        this.maxContentChars = maxContentChars;
    }

    public int getRetentionDays() {
        return retentionDays;
    }

    public void setRetentionDays(int retentionDays) {
        this.retentionDays = retentionDays;
    }
}
