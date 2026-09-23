package com.aitdc.model;

import java.time.LocalDateTime;

/**
 * Skill 实体，对应 ai_td_skill 表。
 *
 * <p>存储 Skill 社区中的技能元数据：名称、描述、作者、下载数、标签、
 * 简介、目录（JSON）、文档（Markdown）、使用示例等。</p>
 *
 * @author ai-tdc
 * @date 2026-07-15
 */
public class Skill {

    private Long id;
    private String name;
    private String description;
    private String author;
    private Integer downloads;
    private String tags;
    private Integer isPublic;
    private Integer feishuEnabled;
    private String systemPrompt;
    private String overview;
    private String catalog;
    private String content;
    private String example;
    private Integer isDeleted;
    private Integer ownerId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    /** 语义化版本号。 */
    private String version;
    /** 解压后所有文件总大小(字节)。 */
    private Long sizeBytes;
    /** 包内文件数量。 */
    private Integer fileCount;
    /** Skill 类型: MARKDOWN_ONLY / WITH_SCRIPTS / WITH_ASSETS。 */
    private String skillType;
    /** 状态：draft=AI自省草稿待审核 / published=已发布 / rejected=已驳回。 */
    private String status;
    /** 被 @技能 调用的次数（使用统计回流）。 */
    private Integer useCount;
    /** 全局技能：所有人免安装即可被索引注入并被 readSkill 读取（内置技能标 TRUE）。 */
    private Boolean isGlobal;

    /** 状态常量：AI 自省生成的草稿 */
    public static final String STATUS_DRAFT = "draft";
    /** 状态常量：已发布 */
    public static final String STATUS_PUBLISHED = "published";
    /** 状态常量：已驳回 */
    public static final String STATUS_REJECTED = "rejected";

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getAuthor() {
        return author;
    }

    public void setAuthor(String author) {
        this.author = author;
    }

    public Integer getDownloads() {
        return downloads;
    }

    public void setDownloads(Integer downloads) {
        this.downloads = downloads;
    }

    public String getTags() {
        return tags;
    }

    public void setTags(String tags) {
        this.tags = tags;
    }

    public Integer getIsPublic() {
        return isPublic;
    }

    public void setIsPublic(Integer isPublic) {
        this.isPublic = isPublic;
    }

    public Integer getFeishuEnabled() {
        return feishuEnabled;
    }

    public void setFeishuEnabled(Integer feishuEnabled) {
        this.feishuEnabled = feishuEnabled;
    }

    public String getSystemPrompt() {
        return systemPrompt;
    }

    public void setSystemPrompt(String systemPrompt) {
        this.systemPrompt = systemPrompt;
    }

    public String getOverview() {
        return overview;
    }

    public void setOverview(String overview) {
        this.overview = overview;
    }

    public String getCatalog() {
        return catalog;
    }

    public void setCatalog(String catalog) {
        this.catalog = catalog;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getExample() {
        return example;
    }

    public void setExample(String example) {
        this.example = example;
    }

    public Integer getIsDeleted() {
        return isDeleted;
    }

    public void setIsDeleted(Integer isDeleted) {
        this.isDeleted = isDeleted;
    }

    public Integer getOwnerId() {
        return ownerId;
    }

    public void setOwnerId(Integer ownerId) {
        this.ownerId = ownerId;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
    }

    public Long getSizeBytes() {
        return sizeBytes;
    }

    public void setSizeBytes(Long sizeBytes) {
        this.sizeBytes = sizeBytes;
    }

    public Integer getFileCount() {
        return fileCount;
    }

    public void setFileCount(Integer fileCount) {
        this.fileCount = fileCount;
    }

    public String getSkillType() {
        return skillType;
    }

    public void setSkillType(String skillType) {
        this.skillType = skillType;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Integer getUseCount() {
        return useCount;
    }

    public void setUseCount(Integer useCount) {
        this.useCount = useCount;
    }

    public Boolean getIsGlobal() {
        return isGlobal;
    }

    public void setIsGlobal(Boolean isGlobal) {
        this.isGlobal = isGlobal;
    }
}
