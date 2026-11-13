package com.aitdc.model;

/**
 * AI 对话生成文档附件（Word/Excel/PDF）的元数据记录。
 *
 * <p>对应 ai_td_chat_attachment 表。文件实体存本地磁盘（存储根目录见
 * {@code ai.tdc.document.storage-dir}），本实体只落元数据，
 * 下载时按 user_id 校验归属。</p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
public class ChatAttachment {

    /** 主键 ID */
    private Long id;

    /** 会话 ID（工具执行线程拿不到 session 上下文时可为空） */
    private String sessionId;

    /** 单轮对话 ID（同上可为空） */
    private String turnId;

    /** 归属用户 ID（下载鉴权依据） */
    private Long userId;

    /** 文件名（展示用，入库前已清洗非法字符） */
    private String fileName;

    /** 文件类型：docx/xlsx/pdf */
    private String fileType;

    /** 磁盘存储相对路径（相对存储根目录） */
    private String filePath;

    /** 文件大小（字节） */
    private Long fileSize;

    /** 状态：success/failed */
    private String status;

    /** 来源：user_upload=用户上传 / ai_generated=AI生成文档 */
    private String source;

    /** 逻辑删除：0未删除/1已删除 */
    private Integer isDeleted;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }

    public String getTurnId() {
        return turnId;
    }

    public void setTurnId(String turnId) {
        this.turnId = turnId;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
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

    public String getFilePath() {
        return filePath;
    }

    public void setFilePath(String filePath) {
        this.filePath = filePath;
    }

    public Long getFileSize() {
        return fileSize;
    }

    public void setFileSize(Long fileSize) {
        this.fileSize = fileSize;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public Integer getIsDeleted() {
        return isDeleted;
    }

    public void setIsDeleted(Integer isDeleted) {
        this.isDeleted = isDeleted;
    }
}
