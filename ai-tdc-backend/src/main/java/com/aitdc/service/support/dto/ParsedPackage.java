package com.aitdc.service.support.dto;

import java.util.List;

/**
 * Skill 压缩包解析过程中的临时数据结构。
 *
 * <p>承载 ZIP 解压后从 SKILL.md frontmatter 提取出的 Skill 元信息
 * (name / description / version / author / tags / overview / example / system_prompt /
 * content / catalog)以及全部已解析文件列表 {@link ParsedFile}。</p>
 *
 * <p>字段以公开直接访问方式使用,以匹配 SkillPackageService 内的临时数据装载流程。</p>
 */
public class ParsedPackage {
    /** Skill 名称。 */
    public String name;
    /** Skill 描述。 */
    public String description;
    /** Skill 版本,默认 1.0.0。 */
    public String version = "1.0.0";
    /** Skill 作者。 */
    public String author;
    /** Skill 标签。 */
    public String tags;
    /** Skill 概述。 */
    public String overview;
    /** Skill 示例。 */
    public String example;
    /** Skill 系统提示词。 */
    public String systemPrompt;
    /** Skill Markdown 正文。 */
    public String content;
    /** Skill 目录(JSON 字符串)。 */
    public String catalog;
    /** 是否全局技能(frontmatter global: true),免安装即可用。 */
    public boolean isGlobal;
    /** 已解析文件列表。 */
    public List<ParsedFile> files;
}
