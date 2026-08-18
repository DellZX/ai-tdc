package com.aitdc.service.support.dto;

/**
 * Skill 压缩包中单个文件的解析结果。
 *
 * <p>承载 ZIP 解压后单个文件的中转信息:相对路径、文件名、扩展名、原始字节内容、
 * 文本内容(若为文本类扩展名)、是否为 SKILL.md 入口文件等。</p>
 *
 * <p>字段以公开直接访问方式使用,以匹配 SkillPackageService 内的临时数据装载流程。</p>
 */
public class ParsedFile {
    /** 文件相对路径(已标准化为正斜杠)。 */
    public String relativePath;
    /** 文件名(不含目录)。 */
    public String fileName;
    /** 文件扩展名(小写,不含点)。 */
    public String ext;
    /** 文件原始字节内容。 */
    public byte[] content;
    /** 文件文本内容(文本类扩展名才有值)。 */
    public String textContent;
    /** 是否为 SKILL.md 入口文件。 */
    public boolean isEntry;
}
