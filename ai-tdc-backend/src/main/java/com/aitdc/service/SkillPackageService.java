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
import java.util.zip.ZipOutputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.aitdc.dto.SkillPackageDownload;
import com.aitdc.mapper.SkillFileMapper;
import com.aitdc.mapper.SkillMapper;
import com.aitdc.model.Skill;
import com.aitdc.model.SkillFile;
import com.aitdc.service.support.dto.ParsedFile;
import com.aitdc.service.support.dto.ParsedPackage;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;

/**
 * Skill 压缩包处理服务: 解压、解析、校验、入库。
 *
 * <p>遵循 Anthropic Agent Skills Specification:
 *  - 根目录必须含 SKILL.md(全大写)
 *  - YAML frontmatter 含 name / description / version / author / tags / global 等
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
     * <p>同名覆盖规则：全局技能仅 admin 可更新；普通技能仅创建者本人可更新；
     * 其余情况拒绝（提示同名冲突）。覆盖保留 skill id / 安装记录 / 下载与使用统计。</p>
     *
     * @param zipFile   ZIP 压缩包
     * @param ownerId   上传者用户 ID
     * @param ownerName 上传者用户名(用于 author 字段)
     * @param admin     上传者是否 admin 角色（全局技能更新校验用）
     * @return 创建或更新后的 Skill(含 id)
     */
    @Transactional
    public Skill processUpload(MultipartFile zipFile, Integer ownerId, String ownerName,
                               boolean admin) throws IOException {
        validateZipFile(zipFile);
        ParsedPackage pkg = doParse(zipFile.getBytes());

        // 同名判定：按名称全局查（不限 owner），命中则走权限校验 + 覆盖更新
        Skill existing = skillMapper.selectByName(pkg.name);
        if (existing != null) {
            // 软删/草稿态不参与覆盖：软删会造僵尸数据，草稿被覆盖等于绕过审核直接发布
            if (existing.getIsDeleted() != null && existing.getIsDeleted() == 1) {
                throw new IllegalArgumentException("名称已被占用（历史技能）: " + pkg.name);
            }
            if ("draft".equals(existing.getStatus())) {
                throw new IllegalArgumentException("存在同名草稿「" + pkg.name + "」，请先在草稿审核中处理");
            }
            boolean global = Boolean.TRUE.equals(existing.getIsGlobal());
            boolean ownerSelf = ownerId != null && ownerId.equals(existing.getOwnerId());
            if (global && !admin) {
                throw new IllegalArgumentException(
                    "「" + pkg.name + "」为全局技能，仅管理员可更新");
            }
            if (!global && !ownerSelf) {
                throw new IllegalArgumentException("已存在同名 Skill: " + pkg.name + "（他人创建，不可覆盖）");
            }
            return updateExistingSkill(existing, pkg);
        }

        // 构建 Skill 元数据
        Skill skill = buildSkillFromPackage(pkg);
        skill.setOwnerId(ownerId);
        if (skill.getAuthor() == null || skill.getAuthor().isBlank()) {
            skill.setAuthor(ownerName);
        }
        skillMapper.insertSkill(skill);

        // 批量插入文件
        List<SkillFile> files = buildSkillFiles(skill.getId(), pkg);
        long totalSize = files.stream().mapToLong(SkillFile::getFileSize).sum();
        if (!files.isEmpty()) {
            skillFileMapper.batchInsert(files);
        }

        // 回填压缩包元信息
        fillPackageInfo(skill, pkg, totalSize);

        log.info("Skill 上传成功: name={}, id={}, files={}, size={}bytes",
            skill.getName(), skill.getId(), pkg.files.size(), totalSize);
        return skill;
    }

    /**
     * 同名覆盖更新：刷新 frontmatter 元信息 + 压缩包信息，文件全量替换。
     * 保留 skill id（安装记录、L0 索引引用不失效）、downloads/use_count、owner、status。
     */
    private Skill updateExistingSkill(Skill existing, ParsedPackage pkg) {
        Skill meta = buildSkillFromPackage(pkg);
        // 正文列（content/catalog/overview/system_prompt/example）一并刷新，
        // 否则详情页与 AI 的 readSkill/L0 注入仍读到旧包内容
        skillMapper.updateSkillPublishMeta(
            existing.getId(), meta.getDescription(), meta.getTags(), meta.getIsGlobal(),
            meta.getContent(), meta.getCatalog(), meta.getOverview(),
            meta.getSystemPrompt(), meta.getExample());

        // 文件全量替换：先删旧再插新
        skillFileMapper.deleteBySkillId(existing.getId());
        List<SkillFile> files = buildSkillFiles(existing.getId(), pkg);
        long totalSize = files.stream().mapToLong(SkillFile::getFileSize).sum();
        if (!files.isEmpty()) {
            skillFileMapper.batchInsert(files);
        }

        String skillType = classifySkillType(pkg.files);
        skillMapper.updateSkillPackageInfo(
            existing.getId(), pkg.version, totalSize, pkg.files.size(), skillType);

        log.info("Skill 同名覆盖更新: name={}, id={}, files={}, size={}bytes",
            existing.getName(), existing.getId(), pkg.files.size(), totalSize);

        // 回传合并后的完整视图（id/owner 沿用旧记录，内容取新包）
        meta.setId(existing.getId());
        meta.setOwnerId(existing.getOwnerId());
        meta.setVersion(pkg.version);
        meta.setSizeBytes(totalSize);
        meta.setFileCount(pkg.files.size());
        meta.setSkillType(skillType);
        return meta;
    }

    /** 由解压结果构建 SkillFile 列表（不含入库） */
    private List<SkillFile> buildSkillFiles(Long skillId, ParsedPackage pkg) {
        List<SkillFile> files = new ArrayList<>();
        for (ParsedFile pf : pkg.files) {
            SkillFile sf = new SkillFile();
            sf.setSkillId(skillId);
            sf.setRelativePath(pf.relativePath);
            sf.setFileName(pf.fileName);
            sf.setFileExt(pf.ext);
            sf.setContent(pf.content);
            sf.setContentText(pf.textContent);
            sf.setFileSize(pf.content.length);
            sf.setIsEntry(pf.isEntry ? 1 : 0);
            files.add(sf);
        }
        return files;
    }

    /** 回填压缩包元信息到 Skill 对象（DB + 内存同步） */
    private void fillPackageInfo(Skill skill, ParsedPackage pkg, long totalSize) {
        String skillType = classifySkillType(pkg.files);
        skillMapper.updateSkillPackageInfo(
            skill.getId(), pkg.version, totalSize, pkg.files.size(), skillType
        );
        skill.setVersion(pkg.version);
        skill.setSizeBytes(totalSize);
        skill.setFileCount(pkg.files.size());
        skill.setSkillType(skillType);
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

    /**
     * 构建 Skill 下载压缩包: 把已存储的文件重新打包为 ZIP。
     * <p>从 SkillController.download 下沉的完整 ZIP 打包逻辑,包含:
     * 1) 查 Skill 元信息与文件列表;2) 校验存在性;
     * 3) 用 ZipOutputStream 重新打包;4) 拼装下载文件名。</p>
     *
     * @param skillId Skill id
     * @return 下载对象(含 ZIP 字节流与文件名);skill 不存在或无文件返回 null
     * @throws IOException 打包过程发生 IO 异常
     */
    public SkillPackageDownload buildSkillPackageDownload(Long skillId) throws IOException {
        Skill skill = skillMapper.selectById(skillId);
        if (skill == null) {
            return null;
        }
        List<SkillFile> files = skillFileMapper.selectWithContentBySkillId(skillId);
        if (files.isEmpty()) {
            return null;
        }

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            for (SkillFile sf : files) {
                ZipEntry entry = new ZipEntry(sf.getRelativePath());
                zos.putNextEntry(entry);
                if (sf.getContent() != null) {
                    zos.write(sf.getContent());
                }
                zos.closeEntry();
            }
        }
        byte[] zipBytes = baos.toByteArray();
        String fileName = skill.getName() + "-v" + (skill.getVersion() != null ? skill.getVersion() : "1.0.0") + ".zip";
        return new SkillPackageDownload(zipBytes, fileName);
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
     * 执行 ZIP 解析: 解压条目 -> 定位入口 -> 解析 frontmatter -> 组装 ParsedPackage。
     * <p>主流程只做编排, 各阶段逻辑在独立私有方法内完成。</p>
     */
    private ParsedPackage doParse(byte[] zipBytes) throws IOException {
        // 阶段1: 解压 ZIP, 校验路径安全与大小限制, 产出 ParsedFile 列表
        List<ParsedFile> files = unzipEntries(zipBytes);
        if (files.isEmpty()) {
            throw new IllegalArgumentException("压缩包内无文件");
        }

        // 阶段2: 定位 SKILL.md 入口文件
        ParsedFile entryFile = locateEntryFile(files);

        // 阶段3: 解析 frontmatter 并组装 ParsedPackage (一次性设置完所有字段)
        // rootDir 作为 frontmatter 缺 name 时的兜底, 从已解压文件中提取
        String rootDir = extractRootDir(files);
        return parseFrontmatterToPackage(entryFile.textContent, files, rootDir);
    }

    /**
     * 解压 ZIP 字节流为 ParsedFile 列表。
     *
     * <p>遍历 ZIP 条目, 跳过目录; 对每个文件:
     * <ol>
     *   <li>路径穿越检查 (禁止 ../ 和绝对路径)</li>
     *   <li>读取内容并校验单文件大小(≤1MB)与累计总大小(≤50MB)</li>
     *   <li>校验文件数上限(≤100)</li>
     *   <li>构造 ParsedFile 并标记是否为入口文件 SKILL.md</li>
     * </ol>
     */
    private List<ParsedFile> unzipEntries(byte[] zipBytes) throws IOException {
        List<ParsedFile> files = new ArrayList<>();
        long totalSize = 0;
        int count = 0;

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
                String normalized = name.replace('\\', '/');

                // 读取文件内容 (校验单文件大小与累计总大小)
                byte[] content = readEntryContent(zis, name);
                totalSize += content.length;
                if (totalSize > MAX_TOTAL_SIZE) {
                    throw new IllegalArgumentException("解压后总大小超过限制 50MB");
                }

                // 构造 ParsedFile 并标记入口
                ParsedFile pf = buildParsedFile(normalized, content);
                if (ENTRY_FILE_NAME.equals(pf.fileName)) {
                    pf.isEntry = true;
                }
                files.add(pf);
            }
        }
        return files;
    }

    /**
     * 读取单个 ZIP 条目内容, 校验单文件大小上限(≤1MB)。
     */
    private byte[] readEntryContent(ZipInputStream zis, String name) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int len;
        while ((len = zis.read(buffer)) > 0) {
            baos.write(buffer, 0, len);
            if (baos.size() > MAX_SINGLE_FILE_SIZE) {
                throw new IllegalArgumentException("文件 " + name + " 超过单文件大小限制 1MB");
            }
        }
        return baos.toByteArray();
    }

    /**
     * 定位入口文件 SKILL.md。
     *
     * @throws IllegalArgumentException 压缩包根目录下未找到 SKILL.md 入口文件
     */
    private ParsedFile locateEntryFile(List<ParsedFile> files) {
        ParsedFile entryFile = files.stream()
            .filter(f -> f.isEntry)
            .findFirst()
            .orElse(null);
        if (entryFile == null) {
            throw new IllegalArgumentException("压缩包根目录下未找到 SKILL.md 入口文件");
        }
        return entryFile;
    }

    /**
     * 从文件列表提取根目录名 (第一个含子目录的文件的顶层目录)。
     * 用于 frontmatter 缺 name 字段时的兜底。
     */
    private String extractRootDir(List<ParsedFile> files) {
        for (ParsedFile pf : files) {
            int slashIdx = pf.relativePath.indexOf('/');
            if (slashIdx > 0) {
                return pf.relativePath.substring(0, slashIdx);
            }
        }
        return null;
    }

    /**
     * 解析 SKILL.md frontmatter 并一次性组装 ParsedPackage 所有字段。
     *
     * <p>组装顺序: frontmatter -> 正文 -> 目录 -> 文件列表 -> name 兜底校验。
     * 若 frontmatter 缺 name 且 rootDir 也为空, 抛 IllegalArgumentException。
     */
    private ParsedPackage parseFrontmatterToPackage(String entryText, List<ParsedFile> files, String rootDir) {
        ParsedPackage pkg = new ParsedPackage();
        Map<String, String> frontmatter = parseFrontmatter(entryText);
        pkg.name = frontmatter.get("name");
        pkg.description = frontmatter.get("description");
        pkg.version = frontmatter.getOrDefault("version", "1.0.0");
        pkg.author = frontmatter.get("author");
        pkg.tags = frontmatter.get("tags");
        pkg.overview = frontmatter.get("overview");
        pkg.example = frontmatter.get("example");
        pkg.systemPrompt = frontmatter.get("system_prompt");
        // frontmatter global: true 标记全局技能(免安装生效的内置技能)
        pkg.isGlobal = Boolean.parseBoolean(frontmatter.getOrDefault("global", "false"));
        pkg.content = extractMarkdownBody(entryText);
        pkg.catalog = buildCatalogFromMarkdown(pkg.content);
        pkg.files = files;

        // frontmatter 缺 name 时用根目录名兜底
        if (pkg.name == null || pkg.name.isBlank()) {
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
        skill.setIsGlobal(pkg.isGlobal);
        skill.setIsPublic(1);
        skill.setIsDeleted(0);
        skill.setFeishuEnabled(0);
        skill.setDownloads(0);
        // 上传包技能直接发布(全局技能也须 status=published 才进 L0 索引)
        skill.setStatus("published");
        // 来源标记为自建(INSERT 显式包含 source 列，不设值会违反 NOT NULL 约束)
        skill.setSource(Skill.SOURCE_SELF);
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
}
