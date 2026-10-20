package com.aitdc.dto;

/**
 * TDC 接口统一交换结果：按 content-type 区分 JSON 文本与文件流。
 *
 * <p>背景（2026-10-20 事故）：export 类接口的响应是 xlsx 文件字节流，
 * 此前按 String 解码后原样塞进工具结果，二进制混入导致历史落库失败。
 * 字节级区分后：文本走原有链路，文件走"上传 FastDFS → 回传下载 URL"链路。</p>
 *
 * @param file        true=文件流响应；false=JSON/文本响应
 * @param text        文本响应内容（file=false 时有效）
 * @param bytes       文件原始字节（file=true 时有效）
 * @param contentType 响应 Content-Type 原文（file=true 时有效，可为 null）
 * @param fileName    从 Content-Disposition 解析的文件名（file=true 时有效，可为 null）
 * @author ai-tdc
 * @date 2026-10-20
 */
public record ToolApiResponse(boolean file, String text, byte[] bytes,
                             String contentType, String fileName) {

    public static ToolApiResponse ofText(String text) {
        return new ToolApiResponse(false, text, null, null, null);
    }

    public static ToolApiResponse ofFile(byte[] bytes, String contentType, String fileName) {
        return new ToolApiResponse(true, null, bytes, contentType, fileName);
    }
}
