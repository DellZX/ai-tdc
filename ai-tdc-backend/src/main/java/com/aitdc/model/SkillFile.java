package com.aitdc.model;

import java.time.LocalDateTime;

/**
 * Skill 文件内容实体,对应 ai_td_skill_file 表。
 *
 * <p>存储 ZIP 压缩包解压后的每个文件。文本类文件同时存储
 * content (bytea) 与 content_text (text),便于全文检索。
 * 二进制类文件仅存 content。</p>
 *
 * @author ai-tdc
 * @date 2026-08-03
 */
public class SkillFile {

    private Long id;
    private Long skillId;
    private String relativePath;
    private String fileName;
    private String fileExt;
    /** 二进制内容(PostgreSQL bytea)。 */
    private byte[] content;
    /** 文本类文件的纯文本(便于全文检索);二进制文件为 null。 */
    private String contentText;
    private Integer fileSize;
    /** 是否为 SKILL.md 入口文件: 1 是 / 0 否。 */
    private Integer isEntry;
    private LocalDateTime createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getSkillId() {
        return skillId;
    }

    public void setSkillId(Long skillId) {
        this.skillId = skillId;
    }

    public String getRelativePath() {
        return relativePath;
    }

    public void setRelativePath(String relativePath) {
        this.relativePath = relativePath;
    }

    public String getFileName() {
        return fileName;
    }

    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public String getFileExt() {
        return fileExt;
    }

    public void setFileExt(String fileExt) {
        this.fileExt = fileExt;
    }

    public byte[] getContent() {
        return content;
    }

    public void setContent(byte[] content) {
        this.content = content;
    }

    public String getContentText() {
        return contentText;
    }

    public void setContentText(String contentText) {
        this.contentText = contentText;
    }

    public Integer getFileSize() {
        return fileSize;
    }

    public void setFileSize(Integer fileSize) {
        this.fileSize = fileSize;
    }

    public Integer getIsEntry() {
        return isEntry;
    }

    public void setIsEntry(Integer isEntry) {
        this.isEntry = isEntry;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
