package com.aitdc.service;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.aitdc.dto.SkillDTO;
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

    private final SkillMapper skillMapper;
    private final SkillInstallMapper skillInstallMapper;
    private final ObjectMapper objectMapper;

    public SkillService(SkillMapper skillMapper, SkillInstallMapper skillInstallMapper) {
        this.skillMapper = skillMapper;
        this.skillInstallMapper = skillInstallMapper;
        this.objectMapper = new ObjectMapper();
    }

    public List<Skill> listPublicSkills() {
        return skillMapper.selectAllPublic();
    }

    public Skill getSkillById(Long id) {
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

    public List<Skill> searchPublic(String kw) {
        if (kw == null || kw.isBlank()) {
            return skillMapper.selectAllPublic().stream().limit(10).toList();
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
        s.setIsPublic(1);
        s.setIsDeleted(0);
        s.setDownloads(0);
        s.setFeishuEnabled(0);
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
