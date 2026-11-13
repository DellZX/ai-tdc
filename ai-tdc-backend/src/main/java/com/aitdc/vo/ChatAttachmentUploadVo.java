package com.aitdc.vo;

/**
 * 用户上传附件结果 VO（前端附件预览条展示用）。
 *
 * <p>响应字段全部使用 snake_case，由 Jackson 全局 snake_case 序列化配置处理
 * （fileName → file_name）。</p>
 *
 * @author ai-tdc
 * @date 2026-10-30
 */
public class ChatAttachmentUploadVo {

    /** 附件 id（发送消息时随 attachmentIds 回传） */
    private Long id;

    /** 展示文件名 */
    private String fileName;

    /** 文件扩展名（png/xlsx/pdf/...） */
    private String fileType;

    /** 文件大小（字节） */
    private Long fileSize;

    /** 下载地址（前端预览/下载走代理接口，不暴露 FastDFS） */
    private String downloadUrl;

    public ChatAttachmentUploadVo() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getFileName() {
        return fileName;
    }

    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public String getFileType() {
        return fileType;
    }

    public void setFileType(String fileType) {
        this.fileType = fileType;
    }

    public Long getFileSize() {
        return fileSize;
    }

    public void setFileSize(Long fileSize) {
        this.fileSize = fileSize;
    }

    public String getDownloadUrl() {
        return downloadUrl;
    }

    public void setDownloadUrl(String downloadUrl) {
        this.downloadUrl = downloadUrl;
    }
}
