package com.aitdc.dto;

/**
 * 文档内嵌图片的中间载体：解析层（PDF/DOCX 提取）产出，VLM 转写层消费。
 *
 * @param data     图片原始字节（PNG/JPEG）
 * @param mimeType 图片 MIME 类型（image/png / image/jpeg）
 *
 * @author ai-tdc
 * @date 2026-10-10
 */
public record EmbeddedImage(byte[] data, String mimeType) {
}
