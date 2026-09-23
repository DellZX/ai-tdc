package com.aitdc.service;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.aitdc.dto.SkillDTO;
import com.aitdc.mapper.SkillFileMapper;
import com.aitdc.mapper.SkillInstallMapper;
import com.aitdc.mapper.SkillMapper;
import com.aitdc.model.Skill;
import com.aitdc.model.SkillFile;
import com.aitdc.model.SkillInstall;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

@Service
public class SkillService {

    private static final Logger log = LoggerFactory.getLogger(SkillService.class);

    /** 技能 L0 索引注入上限: 每条约 40~60 token, 15 条约 900 token 封顶, 防止安装过多撑爆 prompt */
    private static final int SKILL_INDEX_MAX_COUNT = 15;

    private final SkillMapper skillMapper;
    private final SkillInstallMapper skillInstallMapper;
    private final SkillFileMapper skillFileMapper;
    private final JdbcTemplate aiTdcJdbcTemplate;
    private final ObjectMapper objectMapper;
    private final AtomicBoolean globalColumnReady = new AtomicBoolean(false);

    public SkillService(SkillMapper skillMapper,
                        SkillInstallMapper skillInstallMapper,
                        SkillFileMapper skillFileMapper,
                        @Qualifier("aiTdcJdbcTemplate") JdbcTemplate aiTdcJdbcTemplate) {
        this.skillMapper = skillMapper;
        this.skillInstallMapper = skillInstallMapper;
        this.skillFileMapper = skillFileMapper;
        this.aiTdcJdbcTemplate = aiTdcJdbcTemplate;
        this.objectMapper = new ObjectMapper();
    }

    /**
     * 惰性自愈: 为 ai_td_skill 补齐 is_global 与市场同步/质量评分类新列。
     *
     * <p>老库由旧 DDL 建成, 不含这些列; 用 ADD COLUMN IF NOT EXISTS 幂等补齐,
     * 保证查询/写入不因缺列失败, 也兼容新建库(列已存在时跳过)。</p>
     */
    private void ensureSchemaColumns() {
        if (globalColumnReady.get()) {
            return;
        }
        try {
            aiTdcJdbcTemplate.execute(
                "ALTER TABLE ai_td_skill ADD COLUMN IF NOT EXISTS is_global BOOLEAN NOT NULL DEFAULT FALSE");
            aiTdcJdbcTemplate.execute(
                "ALTER TABLE ai_td_skill ADD COLUMN IF NOT EXISTS source VARCHAR(20) NOT NULL DEFAULT 'self'");
            aiTdcJdbcTemplate.execute(
                "ALTER TABLE ai_td_skill ADD COLUMN IF NOT EXISTS source_url VARCHAR(500)");
            aiTdcJdbcTemplate.execute(
                "ALTER TABLE ai_td_skill ADD COLUMN IF NOT EXISTS market_installs INTEGER DEFAULT 0");
            aiTdcJdbcTemplate.execute(
                "ALTER TABLE ai_td_skill ADD COLUMN IF NOT EXISTS review_score INTEGER");
            globalColumnReady.set(true);
        } catch (Exception error) {
            log.warn("Ensure ai_td_skill schema columns failed: {}", error.getMessage());
        }
    }

    public List<Skill> listPublicSkills() {
        return listPublicSkills(null);
    }

    /**
     * 按来源查询已发布技能（广场来源筛选）。
     *
     * @param source 来源：self=内部生成 / market=市场同步；null=全部
     */
    public List<Skill> listPublicSkills(String source) {
        // 读路径同样需要确保新列存在（老库首次访问时幂等补列）
        ensureSchemaColumns();
        return skillMapper.selectAllPublic(source);
    }

    public Skill getSkillById(Long id) {
        ensureSchemaColumns();
        return skillMapper.selectById(id);
    }

    public boolean installSkill(Long skillId, Integer userId) {
        SkillInstall existing = skillInstallMapper.selectInstallBySkillIdAndUserId(skillId, userId);
        if (existing != null) {
            return false;
        }
        SkillInstall record = new SkillInstall();
        record.setSkillId(skillId);
        record.setUserId(userId);
        skillInstallMapper.insertInstall(record);
        skillMapper.incrementDownloads(skillId);
        return true;
    }

    public List<Skill> listInstalledSkills(Integer userId) {
        ensureSchemaColumns();
        return skillInstallMapper.selectInstalledByUserId(userId);
    }

    /**
     * 按技能名解析"当前用户已安装"的技能（供聊天 @技能 注入上下文用）。
     *
     * <p>技能名兼容可选的 @ 前缀；名称不区分大小写；未安装或不存在返回 null。</p>
     *
     * @param userId     当前用户 id
     * @param skillName  @技能名 中的技能名（可带 @ 前缀）
     * @return 匹配的已安装技能；无则 null
     */
    public Skill resolveInstalledSkillByName(Integer userId, String skillName) {
        if (userId == null || skillName == null) {
            return null;
        }
        String target = skillName.trim();
        if (target.startsWith("@")) {
            target = target.substring(1).trim();
        }
        if (target.isEmpty()) {
            return null;
        }
        String name = target;
        return skillInstallMapper.selectInstalledByUserId(userId).stream()
            .filter(s -> s.getName() != null && s.getName().equalsIgnoreCase(name))
            .findFirst()
            .orElse(null);
    }

    // ======================== 全局技能(免安装) + 渐进式披露 ========================

    /**
     * 当前用户可见的技能 L0 索引 = 全部 global 技能 + 该用户已安装技能。
     *
     * <p>合并去重(按 id, global 优先); 排序规则: global 置顶, 其余按 use_count 降序
     * (个人安装的靠使用频次自然沉底); 截断 {@link #SKILL_INDEX_MAX_COUNT} 条,
     * 防止安装过多撑爆 systemPrompt。</p>
     *
     * @param userId   当前用户 id(可为 null, 匿名时只有 global 技能)
     * @param maxCount 索引条目上限
     * @return 可见技能列表(已排序截断)
     */
    public List<Skill> listAvailableSkillIndex(Integer userId, int maxCount) {
        ensureSchemaColumns();
        // global 技能 + 已安装技能按 id 合并去重(global 先放, putIfAbsent 保证 global 优先)
        Map<Long, Skill> merged = new LinkedHashMap<>();
        for (Skill skill : skillMapper.selectAllGlobal()) {
            if (skill.getId() != null) {
                merged.put(skill.getId(), skill);
            }
        }
        if (userId != null) {
            for (Skill skill : skillInstallMapper.selectInstalledByUserId(userId)) {
                if (skill.getId() != null) {
                    merged.putIfAbsent(skill.getId(), skill);
                }
            }
        }
        return merged.values().stream()
            .sorted(Comparator
                .comparing((Skill s) -> !Boolean.TRUE.equals(s.getIsGlobal()))
                .thenComparing(SkillService::useCountOf, Comparator.reverseOrder())
                .thenComparing(Skill::getId))
            .limit(Math.max(maxCount, 0))
            .toList();
    }

    /** use_count 空值按 0 兜底(老数据无使用统计), 避免排序 NPE */
    private static int useCountOf(Skill skill) {
        return skill.getUseCount() == null ? 0 : skill.getUseCount();
    }

    /**
     * 按名称解析"可读"技能: global 技能免安装直接返回;
     * 非 global 必须是该用户已安装的, 否则返回 null。
     *
     * <p>供聊天工具(readSkill)按需读取技能正文时鉴权用; 名称兼容可选 @ 前缀、不区分大小写。</p>
     *
     * @param userId    当前用户 id
     * @param skillName 技能名(可带 @ 前缀)
     * @return 可读的技能; 无则 null
     */
    public Skill resolveReadableSkillByName(Integer userId, String skillName) {
        String target = normalizeSkillName(skillName);
        if (target.isEmpty()) {
            return null;
        }
        ensureSchemaColumns();
        // 第一优先: global 技能免安装直接可读
        for (Skill skill : skillMapper.selectAllGlobal()) {
            if (skill.getName() != null && skill.getName().equalsIgnoreCase(target)) {
                return skill;
            }
        }
        // 其次: 非 global 必须是该用户已安装的
        if (userId == null) {
            return null;
        }
        return skillInstallMapper.selectInstalledByUserId(userId).stream()
            .filter(s -> s.getName() != null && s.getName().equalsIgnoreCase(target))
            .findFirst()
            .orElse(null);
    }

    /** 去掉技能名可选 @ 前缀并 trim; 入参为 null 时返回空串 */
    private static String normalizeSkillName(String skillName) {
        if (skillName == null) {
            return "";
        }
        String target = skillName.trim();
        if (target.startsWith("@")) {
            target = target.substring(1).trim();
        }
        return target;
    }

    /**
     * 技能文件清单(路径 + 说明 + 大小), 供 L3 读取前导航。
     *
     * @param skillId Skill 主键
     * @return 文件简要信息列表(relative_path/file_name/file_size/is_entry)
     */
    public List<Map<String, Object>> listSkillFilesBrief(Long skillId) {
        if (skillId == null) {
            return List.of();
        }
        return skillFileMapper.selectBySkillId(skillId).stream()
            .map(sf -> {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("relative_path", sf.getRelativePath());
                item.put("file_name", sf.getFileName());
                item.put("file_size", sf.getFileSize());
                item.put("is_entry", Integer.valueOf(1).equals(sf.getIsEntry()));
                return item;
            })
            .toList();
    }

    /** 查询某个技能的入口文件(SKILL.md)文本, 供 readSkill 返回正文 */
    public String readSkillEntryContent(Long skillId) {
        if (skillId == null) {
            return null;
        }
        SkillFile entry = skillFileMapper.selectBySkillId(skillId).stream()
            .filter(f -> Integer.valueOf(1).equals(f.getIsEntry()))
            .findFirst()
            .orElse(null);
        return entry != null ? entry.getContentText() : null;
    }

    /** 查询某个技能的指定附件文本(按包内相对路径), 供 readSkillFile 返回 L3 内容 */
    public String readSkillFileContent(Long skillId, String relativePath) {
        if (skillId == null || relativePath == null || relativePath.isBlank()) {
            return null;
        }
        SkillFile file = skillFileMapper.selectBySkillIdAndPath(skillId, relativePath.trim());
        return file != null ? file.getContentText() : null;
    }

    /**
     * 按路径后缀兜底查询附件文本。
     *
     * <p>上传 ZIP 时 relative_path 可能带根目录前缀(如 {@code TDC数据查询图谱/references/x.md}),
     * 而模型按正文引用传的是 {@code references/x.md}, 精确匹配未命中时用「/ + 路径」后缀匹配兜底。</p>
     *
     * @param skillId      Skill 主键
     * @param relativePath 不含根目录前缀的相对路径
     * @return 匹配文件文本; 无则 null
     */
    public String readSkillFileContentBySuffix(Long skillId, String relativePath) {
        if (skillId == null || relativePath == null || relativePath.isBlank()) {
            return null;
        }
        String suffix = "/" + relativePath.trim();
        return skillFileMapper.selectBySkillId(skillId).stream()
            .filter(f -> f.getRelativePath() != null && f.getRelativePath().endsWith(suffix))
            .findFirst()
            .map(SkillFile::getContentText)
            .orElse(null);
    }

    /** 更新技能的全局标记(管理端把技能设为内置/取消内置), 返回是否更新成功 */
    public boolean updateGlobalFlag(Long skillId, boolean isGlobal) {
        ensureSchemaColumns();
        return skillMapper.updateGlobalFlag(skillId, isGlobal) > 0;
    }

    public List<Skill> searchPublic(String kw) {
        ensureSchemaColumns();
        if (kw == null || kw.isBlank()) {
            return skillMapper.selectAllPublic(null).stream().limit(10).toList();
        }
        // 转义 ILIKE 通配符,防止用户输入 % _ 改变匹配语义;
        // SQL 层通过 ILIKE ... ESCAPE '\' 应用此转义结果
        return skillMapper.searchPublic(escapeLikePattern(kw));
    }

    /**
     * 转义 PostgreSQL ILIKE 通配符。
     * 顺序: 先转义反斜杠本身,再转义 % 和 _,保证转义字符自身不被二次解释。
     *
     * @param keyword 原始用户输入
     * @return 已转义的关键词,可直接拼入 ILIKE CONCAT('%', ?, '%') ESCAPE '\'
     */
    private static String escapeLikePattern(String keyword) {
        if (keyword == null) {
            return null;
        }
        return keyword
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }

    @Transactional
    public boolean uninstallSkill(Long skillId, Integer userId) {
        SkillInstall existing = skillInstallMapper.selectInstallBySkillIdAndUserId(skillId, userId);
        if (existing == null) {
            return false;
        }
        skillInstallMapper.uninstall(skillId, userId);
        skillMapper.decrementDownloads(skillId);
        return true;
    }

    public Skill createSkill(Skill s) {
        ensureSchemaColumns();
        s.setIsPublic(1);
        s.setIsDeleted(0);
        s.setDownloads(0);
        s.setFeishuEnabled(0);
        // 全局标记兜底: 仅在未显式设置时置 false, 上传路径的 frontmatter global: true 不被覆盖
        if (s.getIsGlobal() == null) {
            s.setIsGlobal(false);
        }
        // 来源兜底: 内部生成
        if (s.getSource() == null || s.getSource().isBlank()) {
            s.setSource(Skill.SOURCE_SELF);
        }
        // 市场热度兜底
        if (s.getMarketInstalls() == null) {
            s.setMarketInstalls(0);
        }
        // 状态兜底：用户手工创建默认已发布；AI 自省草稿由调用方显式设为 draft
        if (s.getStatus() == null) {
            s.setStatus(Skill.STATUS_PUBLISHED);
        }
        s.setCreatedAt(LocalDateTime.now());
        s.setUpdatedAt(LocalDateTime.now());
        if (s.getCatalog() == null) {
            s.setCatalog("[]");
        }
        skillMapper.insertSkill(s);
        return s;
    }

    // ======================== Skill 草稿审核 + 使用统计回流 ========================

    /** 按名称精确查询（含草稿，供自省生成草稿时查重，名称唯一） */
    public Skill findByName(String name) {
        return skillMapper.selectByName(name);
    }

    /** 待审核的 AI 自省草稿列表（审核管理页用） */
    public List<Skill> listDraftSkills() {
        return skillMapper.selectDrafts();
    }

    /** 发布草稿（draft→published），仅 draft 状态可流转 */
    public boolean publishDraft(Long id) {
        return skillMapper.updateStatus(id, Skill.STATUS_PUBLISHED) > 0;
    }

    /** 驳回草稿（draft→rejected），仅 draft 状态可流转 */
    public boolean rejectDraft(Long id) {
        return skillMapper.updateStatus(id, Skill.STATUS_REJECTED) > 0;
    }

    /** @技能 被调用时使用次数 +1（使用统计回流，供技能市场排序与自省分析） */
    public void recordSkillUse(Long skillId) {
        skillMapper.incrementUseCount(skillId);
    }

    public boolean deleteSkill(Long id, Integer userId) {
        return skillMapper.softDeleteSkill(id, userId) > 0;
    }

    public Skill findByNameAndOwner(String name, Integer uid) {
        return skillMapper.selectByNameAndOwner(name, uid);
    }

    public List<Map<String, Object>> getLeaderboard() {
        return skillMapper.selectLeaderboard();
    }

    // ======================== Controller 业务下沉 ========================

    /**
     * 从 DTO 组装 Skill 并入库(字段映射 + 默认值设置均在此完成)。
     * <p>从 SkillController.create 下沉的字段组装逻辑。</p>
     *
     * @param dto      前端请求 DTO
     * @param userId   当前用户 id(作为 owner_id)
     * @param author   作者名(由 CurrentUserService 解析)
     * @return 入库后的 Skill(含 id)
     */
    public Skill createSkillFromDto(SkillDTO dto, Integer userId, String author) {
        Skill skill = new Skill();
        skill.setName(dto.getName());
        skill.setDescription(dto.getDescription());
        skill.setAuthor(author);
        skill.setTags(dto.getTags());
        skill.setSystemPrompt(dto.getSystemPrompt());
        skill.setOverview(dto.getOverview());
        skill.setContent(dto.getContent());
        skill.setExample(dto.getExample());
        // 全局技能标记: 勾选后所有人免安装可用(内置技能)
        skill.setIsGlobal(Boolean.TRUE.equals(dto.getIsGlobal()));
        skill.setOwnerId(userId);
        if (dto.getCatalog() != null) {
            skill.setCatalog(dto.getCatalog());
        }
        return createSkill(skill);
    }

    /**
     * 把 Skill 实体转换为前端响应 DTO(snake_case key 的 Map)。
     * <p>从 SkillController.toDto 下沉的字段映射逻辑,包含 tags 拆分与 catalog JSON 解析。</p>
     */
    public Map<String, Object> toSkillDto(Skill skill) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", skill.getId());
        dto.put("name", skill.getName());
        dto.put("description", skill.getDescription());
        dto.put("author", skill.getAuthor());
        dto.put("downloads", skill.getDownloads());
        dto.put("tags", parseTags(skill.getTags()));
        dto.put("is_public", Integer.valueOf(1).equals(skill.getIsPublic()));
        dto.put("feishu_enabled", Integer.valueOf(1).equals(skill.getFeishuEnabled()));
        dto.put("system_prompt", skill.getSystemPrompt());
        dto.put("overview", skill.getOverview());
        dto.put("catalog", parseCatalog(skill.getCatalog()));
        dto.put("content", skill.getContent());
        dto.put("example", skill.getExample());
        dto.put("owner_id", skill.getOwnerId());
        dto.put("version", skill.getVersion());
        dto.put("size_bytes", skill.getSizeBytes());
        dto.put("file_count", skill.getFileCount());
        dto.put("skill_type", skill.getSkillType());
        dto.put("status", skill.getStatus());
        dto.put("use_count", skill.getUseCount());
        dto.put("is_global", Boolean.TRUE.equals(skill.getIsGlobal()));
        dto.put("source", skill.getSource() == null ? Skill.SOURCE_SELF : skill.getSource());
        dto.put("source_url", skill.getSourceUrl());
        dto.put("market_installs", skill.getMarketInstalls());
        dto.put("review_score", skill.getReviewScore());
        return dto;
    }

    /**
     * 把 SkillFile 实体转换为文件列表 DTO(不含 BLOB content,只返回元信息)。
     * <p>从 SkillController.toFileDto 下沉的字段映射逻辑。</p>
     */
    public Map<String, Object> toFileDto(SkillFile sf) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", sf.getId());
        dto.put("skill_id", sf.getSkillId());
        dto.put("relative_path", sf.getRelativePath());
        dto.put("file_name", sf.getFileName());
        dto.put("file_ext", sf.getFileExt());
        dto.put("file_size", sf.getFileSize());
        dto.put("is_entry", Integer.valueOf(1).equals(sf.getIsEntry()));
        return dto;
    }

    /** 把逗号分隔的 tags 字符串拆分为列表;空值返回空列表。 */
    private List<String> parseTags(String tags) {
        if (tags == null || tags.isBlank()) {
            return List.of();
        }
        return Arrays.stream(tags.split(","))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .toList();
    }

    /** 把 catalog JSON 字符串解析为 List<Map>;解析失败或空值返回空列表。 */
    private List<Map<String, String>> parseCatalog(String catalog) {
        if (catalog == null || catalog.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(catalog, new TypeReference<List<Map<String, String>>>() {});
        } catch (JsonProcessingException e) {
            log.warn("[Skill] catalog JSON 解析失败,返回空列表: {}", e.getMessage());
            return List.of();
        }
    }
}
