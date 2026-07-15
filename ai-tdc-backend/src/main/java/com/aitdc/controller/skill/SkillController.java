package com.aitdc.controller.skill;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.model.BackendUser;
import com.aitdc.model.Skill;
import com.aitdc.service.SkillService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Skill 技能市场控制器。
 *
 * <p>提供公开技能列表、技能详情、用户安装与已安装列表等接口。</p>
 *
 * @author ai-tdc
 * @date 2026-07-15
 */
@RestController
@RequestMapping("/ai-tdc/skills")
public class SkillController {

    private final SkillService skillService;
    private final ObjectMapper objectMapper;

    public SkillController(SkillService skillService) {
        this.skillService = skillService;
        this.objectMapper = new ObjectMapper();
    }

    /**
     * 获取所有公开技能列表。
     *
     * @return 技能列表
     */
    @GetMapping
    public Map<String, Object> list() {
        List<Skill> skills = skillService.listPublicSkills();
        List<Map<String, Object>> data = skills.stream()
            .map(this::toDto)
            .toList();
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 0);
        response.put("data", data);
        return response;
    }

    /**
     * 获取技能详情。
     *
     * @param id 技能 ID
     * @return 技能详情
     */
    @GetMapping("/{id}")
    public Map<String, Object> detail(@PathVariable Long id) {
        Skill skill = skillService.getSkillById(id);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 0);
        response.put("data", skill != null ? toDto(skill) : null);
        return response;
    }

    /**
     * 安装技能（为当前登录用户）。
     *
     * @param id 技能 ID
     * @return 安装结果
     */
    @PostMapping("/{id}/install")
    public Map<String, Object> install(@PathVariable Long id) {
        Integer userId = currentUserId();
        if (userId == null) {
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("code", 401);
            response.put("message", "请先登录");
            return response;
        }
        boolean installed = skillService.installSkill(id, userId);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 0);
        response.put("message", installed ? "安装成功" : "已安装过");
        return response;
    }

    /**
     * 获取当前用户已安装的技能列表。
     *
     * @return 已安装技能列表
     */
    @GetMapping("/installed")
    public Map<String, Object> installed() {
        Integer userId = currentUserId();
        if (userId == null) {
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("code", 0);
            response.put("data", List.of());
            return response;
        }
        List<Skill> skills = skillService.listInstalledSkills(userId);
        List<Map<String, Object>> data = skills.stream()
            .map(this::toDto)
            .toList();
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 0);
        response.put("data", data);
        return response;
    }

    /**
     * 从 SecurityContextHolder 获取当前登录用户 ID。
     *
     * @return 用户 ID，未登录返回 null
     */
    private Integer currentUserId() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            return null;
        }
        Object principal = auth.getPrincipal();
        if (principal instanceof BackendUser user) {
            return user.getId();
        }
        return null;
    }

    /**
     * 将 Skill 实体转换为 snake_case 的 DTO Map。
     *
     * <p>tags（逗号分隔字符串）拆分为数组；catalog（JSON 数组字符串）解析为 List；
     * isPublic / feishuEnabled（0/1）转换为布尔值。</p>
     *
     * @param skill 技能实体
     * @return DTO Map
     */
    private Map<String, Object> toDto(Skill skill) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", skill.getId());
        dto.put("name", skill.getName());
        dto.put("description", skill.getDescription());
        dto.put("author", skill.getAuthor());
        dto.put("downloads", skill.getDownloads());
        dto.put("tags", parseTags(skill.getTags()));
        dto.put("is_public", Integer.valueOf(1).equals(skill.getIsPublic()));
        dto.put("feishu_enabled", Integer.valueOf(1).equals(skill.getFeishuEnabled()));
        dto.put("overview", skill.getOverview());
        dto.put("catalog", parseCatalog(skill.getCatalog()));
        dto.put("content", skill.getContent());
        dto.put("example", skill.getExample());
        return dto;
    }

    /**
     * 将逗号分隔的 tags 字符串拆分为数组。
     *
     * @param tags 标签字符串
     * @return 标签数组
     */
    private List<String> parseTags(String tags) {
        if (tags == null || tags.isBlank()) {
            return List.of();
        }
        return Arrays.stream(tags.split(","))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .toList();
    }

    /**
     * 将 catalog JSON 数组字符串解析为 List<Map>。
     *
     * @param catalog JSON 数组字符串
     * @return 目录列表
     */
    private List<Map<String, String>> parseCatalog(String catalog) {
        if (catalog == null || catalog.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(catalog, new TypeReference<List<Map<String, String>>>() {});
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }
}
