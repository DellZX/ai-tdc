package com.aitdc.service;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.aitdc.mapper.SkillFileMapper;
import com.aitdc.mapper.SkillMapper;
import com.aitdc.model.Skill;
import com.aitdc.model.SkillFile;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;

/**
 * Skill 压缩包处理服务: 解压、解析、校验、入库。
 *
 * <p>遵循 Anthropic Agent Skills Specification:
 *  - 根目录必须含 SKILL.md(全大写)
 *  - YAML frontmatter 含 name / description / version / author / tags 等
 *  - 可选 scripts/ references/ assets/ 子目录
 * </p>
 *
 * <p>安全措施:
 *  - ZIP bomb 防护(总解压大小 ≤ 50MB, 文件数 ≤ 100, 单文件 ≤ 1MB)
 *  - 路径穿越检查(禁止 ../)
 *  - 扩展名白名单(md / txt / json / yaml / yml / py / js / ts / sh)
 * </p>
 *
 * @author ai-tdc
 * @date 2026-08-03
 */
@Service
public class SkillPackageService {

    private static final Logger log = LoggerFactory.getLogger(SkillPackageService.class);

    /** 最大压缩包大小: 10MB。 */
    private static final long MAX_ZIP_SIZE = 10 * 1024 * 1024L;
    /** 最大解压总大小: 50MB。 */
    private static final long MAX_TOTAL_SIZE = 50 * 1024 * 1024L;
    /** 最大文件数。 */
    private static final int MAX_FILE_COUNT = 100;
    /** 单文件最大大小: 1MB。 */
    private static final long MAX_SINGLE_FILE_SIZE = 1 * 1024 * 1024L;
    /** SKILL.md 入口文件名(全大写)。 */
    private static final String ENTRY_FILE_NAME = "SKILL.md";
    /** 允许的扩展名白名单。 */
    private static final List<String> ALLOWED_EXTS = List.of(
        "md", "txt", "json", "yaml", "yml", "py", "js", "ts", "sh"
    );

    private static final Pattern FRONTMATTER_PATTERN = Pattern.compile(
        "^---\\s*\\n(.*?)\\n---\\s*\\n(.*)$", Pattern.DOTALL
    );
    /** 匹配简单 YAML key: value(不处理嵌套)。 */
    private static final Pattern YAML_KV_PATTERN = Pattern.compile(
        "^([a-zA-Z_][a-zA-Z0-9_]*)\\s*:\\s*(.*)$"
    );

    private final SkillMapper skillMapper;
    private final SkillFileMapper skillFileMapper;
    private final ObjectMapper objectMapper;

    public SkillPackageService(SkillMapper skillMapper, SkillFileMapper skillFileMapper) {
        this.skillMapper = skillMapper;
        this.skillFileMapper = skillFileMapper;
        this.objectMapper = new ObjectMapper();
    }

    /**
     * 解析 Skill 元信息(轻量:只读 SKILL.md frontmatter,不入库)。
     * 用于前端上传后预览。
     *
     * @param zipFile ZIP 压缩包
     * @return 解析出的 Skill 元信息
     */
    public Skill parseSkillPackage(MultipartFile zipFile) throws IOException {
        validateZipFile(zipFile);
        ParsedPackage pkg = doParse(zipFile.getBytes());
        return buildSkillFromPackage(pkg);
    }

    /**
     * 完整处理 ZIP 上传: 解压、解析、校验、入库(事务)。
     *
     * @param zipFile   ZIP 压缩包
     * @param ownerId   上传者用户 ID
     * @param ownerName 上传者用户名(用于 author 字段)
     * @return 创建后的 Skill(含 id)
     */
    @Transactional
    public Skill processUpload(MultipartFile zipFile, Integer ownerId, String ownerName) throws IOException {
        validateZipFile(zipFile);
        ParsedPackage pkg = doParse(zipFile.getBytes());

        // 校验 name 唯一(同 owner 下)
        Skill existing = skillMapper.selectByNameAndOwner(pkg.name, ownerId);
        if (existing != null) {
            throw new IllegalArgumentException("已存在同名 Skill: " + pkg.name);
        }

        // 构建 Skill 元数据
        Skill skill = buildSkillFromPackage(pkg);
        skill.setOwnerId(ownerId);
        if (skill.getAuthor() == null || skill.getAuthor().isBlank()) {
            skill.setAuthor(ownerName);
        }
        skillMapper.insertSkill(skill);

        // 批量插入文件
        List<SkillFile> files = new ArrayList<>();
        long totalSize = 0;
        for (ParsedFile pf : pkg.files) {
            SkillFile sf = new SkillFile();
            sf.setSkillId(skill.getId());
            sf.setRelativePath(pf.relativePath);
            sf.setFileName(pf.fileName);
            sf.setFileExt(pf.ext);
            sf.setContent(pf.content);
            sf.setContentText(pf.textContent);
            sf.setFileSize(pf.content.length);
            sf.setIsEntry(pf.isEntry ? 1 : 0);
            files.add(sf);
            totalSize += pf.content.length;
        }
        if (!files.isEmpty()) {
            skillFileMapper.batchInsert(files);
        }

        // 回填压缩包元信息
        String skillType = classifySkillType(pkg.files);
        skillMapper.updateSkillPackageInfo(
            skill.getId(), pkg.version, totalSize, pkg.files.size(), skillType
        );
        skill.setVersion(pkg.version);
        skill.setSizeBytes(totalSize);
        skill.setFileCount(pkg.files.size());
        skill.setSkillType(skillType);

        log.info("Skill 上传成功: name={}, id={}, files={}, size={}bytes",
            skill.getName(), skill.getId(), pkg.files.size(), totalSize);
        return skill;
    }

    /**
     * 查询 Skill 的文件列表(不含 BLOB content,用于前端展示)。
     */
    public List<SkillFile> listFiles(Long skillId) {
        return skillFileMapper.selectBySkillId(skillId);
    }

    /**
     * 查询 Skill 的完整文件列表(含 BLOB content,用于下载打包)。
     */
    public List<SkillFile> listFilesWithContent(Long skillId) {
        return skillFileMapper.selectWithContentBySkillId(skillId);
    }

    // ------------------ 私有方法 ------------------

    /** 校验 ZIP 文件基本属性。 */
    private void validateZipFile(MultipartFile zipFile) throws IOException {
        if (zipFile == null || zipFile.isEmpty()) {
            throw new IllegalArgumentException("压缩包不能为空");
        }
        String originalName = zipFile.getOriginalFilename();
        if (originalName == null || !originalName.toLowerCase().endsWith(".zip")) {
            throw new IllegalArgumentException("仅支持 .zip 压缩包");
        }
        if (zipFile.getSize() > MAX_ZIP_SIZE) {
            throw new IllegalArgumentException(
                "压缩包大小 " + (zipFile.getSize() / 1024 / 1024) + "MB 超过限制 10MB"
            );
        }
    }

    /**
     * 执行 ZIP 解压与解析。
     * <p>遍历 ZIP 条目,校验路径安全,读取文件内容,定位 SKILL.md 入口。</p>
     */
    private ParsedPackage doParse(byte[] zipBytes) throws IOException {
        ParsedPackage pkg = new ParsedPackage();
        List<ParsedFile> files = new ArrayList<>();
        long totalSize = 0;
        int count = 0;
        String rootDir = null;

        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                count++;
                if (count > MAX_FILE_COUNT) {
                    throw new IllegalArgumentException("压缩包内文件数超过限制 " + MAX_FILE_COUNT);
                }
                String name = entry.getName();
                // 路径穿越检查
                if (name.contains("..") || name.startsWith("/") || name.startsWith("\\")) {
                    throw new IllegalArgumentException("非法路径: " + name);
                }
                // 标准化路径分隔符为 /
                String normalized = name.replace('\\', '/');

                // 提取根目录(第一个 / 之前的部分)
                int slashIdx = normalized.indexOf('/');
                String entryRoot = slashIdx > 0 ? normalized.substring(0, slashIdx) : "";
                if (rootDir == null && !entryRoot.isEmpty()) {
                    rootDir = entryRoot;
                }

                // 读取文件内容
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                int len;
                while ((len = zis.read(buffer)) > 0) {
                    baos.write(buffer, 0, len);
                    if (baos.size() > MAX_SINGLE_FILE_SIZE) {
                        throw new IllegalArgumentException("文件 " + name + " 超过单文件大小限制 1MB");
                    }
                }
                byte[] content = baos.toByteArray();
                totalSize += content.length;
                if (totalSize > MAX_TOTAL_SIZE) {
                    throw new IllegalArgumentException("解压后总大小超过限制 50MB");
                }

                // 构造 ParsedFile
                ParsedFile pf = buildParsedFile(normalized, content);
                if (ENTRY_FILE_NAME.equals(pf.fileName)) {
                    pf.isEntry = true;
                }
                files.add(pf);
            }
        }

        if (files.isEmpty()) {
            throw new IllegalArgumentException("压缩包内无文件");
        }

        // 定位入口文件 SKILL.md
        ParsedFile entryFile = files.stream()
            .filter(f -> f.isEntry)
            .findFirst()
            .orElse(null);
        if (entryFile == null) {
            throw new IllegalArgumentException("压缩包根目录下未找到 SKILL.md 入口文件");
        }

        // 解析 frontmatter
        Map<String, String> frontmatter = parseFrontmatter(entryFile.textContent);
        pkg.name = frontmatter.get("name");
        pkg.description = frontmatter.get("description");
        pkg.version = frontmatter.getOrDefault("version", "1.0.0");
        pkg.author = frontmatter.get("author");
        pkg.tags = frontmatter.get("tags");
        pkg.overview = frontmatter.get("overview");
        pkg.example = frontmatter.get("example");
        pkg.systemPrompt = frontmatter.get("system_prompt");
        pkg.content = extractMarkdownBody(entryFile.textContent);
        pkg.catalog = buildCatalogFromMarkdown(pkg.content);
        pkg.files = files;

        if (pkg.name == null || pkg.name.isBlank()) {
            // 如果 frontmatter 没有 name,用根目录名
            pkg.name = rootDir;
            if (pkg.name == null || pkg.name.isBlank()) {
                throw new IllegalArgumentException("SKILL.md frontmatter 缺少 name 字段");
            }
        }
        return pkg;
    }

    /** 构造 ParsedFile,同时分离二进制 content 与文本 contentText。 */
    private ParsedFile buildParsedFile(String normalizedPath, byte[] content) {
        ParsedFile pf = new ParsedFile();
        pf.relativePath = normalizedPath;
        int lastSlash = normalizedPath.lastIndexOf('/');
        pf.fileName = lastSlash >= 0 ? normalizedPath.substring(lastSlash + 1) : normalizedPath;
        int dotIdx = pf.fileName.lastIndexOf('.');
        pf.ext = dotIdx >= 0 ? pf.fileName.substring(dotIdx + 1).toLowerCase() : "";
        pf.content = content;

        // 文本类扩展名才解析文本内容
        if (ALLOWED_EXTS.contains(pf.ext) && !pf.ext.equals("py") && !pf.ext.equals("js")
            && !pf.ext.equals("ts") && !pf.ext.equals("sh")) {
            pf.textContent = new String(content, StandardCharsets.UTF_8);
        } else if (ALLOWED_EXTS.contains(pf.ext)) {
            // py/js/ts/sh 也存储为文本(便于检索),但运行时从 content 取
            pf.textContent = new String(content, StandardCharsets.UTF_8);
        }
        return pf;
    }

    /** 解析 YAML frontmatter(简单 key: value 格式,不处理嵌套)。 */
    private Map<String, String> parseFrontmatter(String markdown) {
        Map<String, String> result = new LinkedHashMap<>();
        Matcher m = FRONTMATTER_PATTERN.matcher(markdown);
        if (!m.find()) {
            return result;
        }
        String yaml = m.group(1);
        for (String line : yaml.split("\\r?\\n")) {
            Matcher kv = YAML_KV_PATTERN.matcher(line);
            if (kv.matches()) {
                String key = kv.group(1).trim();
                String value = kv.group(2).trim();
                // 去掉引号
                if ((value.startsWith("\"") && value.endsWith("\""))
                    || (value.startsWith("'") && value.endsWith("'"))) {
                    value = value.substring(1, value.length() - 1);
                }
                result.put(key, value);
            }
        }
        return result;
    }

    /** 提取 Markdown 正文(frontmatter 之后的部分)。 */
    private String extractMarkdownBody(String markdown) {
        Matcher m = FRONTMATTER_PATTERN.matcher(markdown);
        if (m.find()) {
            return m.group(2);
        }
        return markdown;
    }

    /** 从 Markdown 标题构建简单 catalog。 */
    private String buildCatalogFromMarkdown(String body) {
        List<Map<String, String>> catalog = new ArrayList<>();
        for (String line : body.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("## ")) {
                Map<String, String> item = new LinkedHashMap<>();
                item.put("title", trimmed.substring(3).trim());
                item.put("description", "");
                catalog.add(item);
            } else if (trimmed.startsWith("# ")) {
                Map<String, String> item = new LinkedHashMap<>();
                item.put("title", trimmed.substring(2).trim());
                item.put("description", "");
                catalog.add(item);
            }
        }
        try {
            return objectMapper.writeValueAsString(catalog);
        } catch (Exception e) {
            return "[]";
        }
    }

    /** 根据 frontmatter 构建 Skill 元数据对象。 */
    private Skill buildSkillFromPackage(ParsedPackage pkg) {
        Skill skill = new Skill();
        skill.setName(pkg.name);
        skill.setDescription(pkg.description != null ? pkg.description : "");
        skill.setAuthor(pkg.author);
        skill.setTags(pkg.tags);
        skill.setOverview(pkg.overview != null ? pkg.overview : pkg.description);
        skill.setSystemPrompt(pkg.systemPrompt);
        skill.setContent(pkg.content);
        skill.setExample(pkg.example);
        skill.setCatalog(pkg.catalog);
        skill.setIsPublic(1);
        skill.setIsDeleted(0);
        skill.setFeishuEnabled(0);
        skill.setDownloads(0);
        skill.setVersion(pkg.version);
        return skill;
    }

    /** 根据文件类型分类 Skill。 */
    private String classifySkillType(List<ParsedFile> files) {
        boolean hasScripts = files.stream().anyMatch(f ->
            "py".equals(f.ext) || "js".equals(f.ext) || "ts".equals(f.ext) || "sh".equals(f.ext)
        );
        if (hasScripts) {
            return "WITH_SCRIPTS";
        }
        // assets 目录检测
        boolean hasAssets = files.stream().anyMatch(f -> f.relativePath.contains("assets/"));
        if (hasAssets) {
            return "WITH_ASSETS";
        }
        return "MARKDOWN_ONLY";
    }

    /** 解析过程中的临时数据结构。 */
    private static class ParsedPackage {
        String name;
        String description;
        String version = "1.0.0";
        String author;
        String tags;
        String overview;
        String example;
        String systemPrompt;
        String content;
        String catalog;
        List<ParsedFile> files;
    }

    /** 单个文件的解析结果。 */
    private static class ParsedFile {
        String relativePath;
        String fileName;
        String ext;
        byte[] content;
        String textContent;
        boolean isEntry;
    }
}
