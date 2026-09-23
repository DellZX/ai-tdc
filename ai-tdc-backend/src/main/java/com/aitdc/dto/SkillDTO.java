package com.aitdc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Skill 创建/更新 DTO。
 *
 * <p>对应 {@code POST /ai-tdc/skills} 的请求体。</p>
 *
 * @author ai-tdc
 */
public class SkillDTO {
    @NotBlank(message = "name不能为空")
    @Size(max = 100, message = "name长度不能超过100")
    private String name;

    @NotBlank(message = "description不能为空")
    @Size(max = 500, message = "description长度不能超过500")
    private String description;

    @Size(max = 500, message = "tags长度不能超过500")
    private String tags;

    @NotBlank(message = "systemPrompt不能为空")
    @Size(max = 4000, message = "systemPrompt长度不能超过4000")
    private String systemPrompt;

    @Size(max = 2000, message = "overview长度不能超过2000")
    private String overview;

    @Size(max = 4000, message = "catalog长度不能超过4000")
    private String catalog;

    @NotBlank(message = "content不能为空")
    @Size(max = 20000, message = "content长度不能超过20000")
    private String content;

    @Size(max = 4000, message = "example长度不能超过4000")
    private String example;

    /** 全局技能：true 时所有人免安装即可使用（内置技能） */
    private Boolean isGlobal;

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getTags() { return tags; }
    public void setTags(String tags) { this.tags = tags; }
    public String getSystemPrompt() { return systemPrompt; }
    public void setSystemPrompt(String systemPrompt) { this.systemPrompt = systemPrompt; }
    public String getOverview() { return overview; }
    public void setOverview(String overview) { this.overview = overview; }
    public String getCatalog() { return catalog; }
    public void setCatalog(String catalog) { this.catalog = catalog; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public String getExample() { return example; }
    public void setExample(String example) { this.example = example; }
    public Boolean getIsGlobal() { return isGlobal; }
    public void setIsGlobal(Boolean isGlobal) { this.isGlobal = isGlobal; }
}
