package com.aitdc.controller.skill;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.model.BackendUser;
import com.aitdc.model.Skill;
import com.aitdc.service.SkillService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/ai-tdc/skills")
public class SkillController {

    private final SkillService skillService;
    private final ObjectMapper objectMapper;

    public SkillController(SkillService skillService) {
        this.skillService = skillService;
        this.objectMapper = new ObjectMapper();
    }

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

    @GetMapping("/search")
    public Map<String, Object> search(@RequestParam(required = false) String keyword) {
        List<Skill> skills = skillService.searchPublic(keyword);
        List<Map<String, Object>> data = skills.stream()
            .map(this::toDto)
            .toList();
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 0);
        response.put("data", data);
        return response;
    }

    @GetMapping("/leaderboard")
    public Map<String, Object> leaderboard() {
        List<Map<String, Object>> data = skillService.getLeaderboard();
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 0);
        response.put("data", data);
        return response;
    }

    @GetMapping("/{id}")
    public Map<String, Object> detail(@PathVariable Long id) {
        Skill skill = skillService.getSkillById(id);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 0);
        response.put("data", skill != null ? toDto(skill) : null);
        return response;
    }

    @PostMapping("/{id}/install")
    public Map<String, Object> install(@PathVariable Long id) {
        Integer userId = currentUserId();
        if (userId == null) {
            return error(401, "请先登录");
        }
        boolean installed = skillService.installSkill(id, userId);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 0);
        response.put("message", installed ? "安装成功" : "已安装过");
        return response;
    }

    @PostMapping("/{id}/uninstall")
    public Map<String, Object> uninstall(@PathVariable Long id) {
        Integer userId = currentUserId();
        if (userId == null) {
            return error(401, "请先登录");
        }
        boolean uninstalled = skillService.uninstallSkill(id, userId);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 0);
        response.put("message", uninstalled ? "卸载成功" : "未安装该技能");
        return response;
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable Long id) {
        Integer userId = currentUserId();
        if (userId == null) {
            return error(401, "请先登录");
        }
        boolean deleted = skillService.deleteSkill(id, userId);
        Map<String, Object> response = new LinkedHashMap<>();
        if (deleted) {
            response.put("code", 0);
            response.put("message", "删除成功");
        } else {
            response.put("code", 403);
            response.put("message", "无权删除该技能");
        }
        return response;
    }

    @PostMapping
    public Map<String, Object> create(@RequestBody SkillDTO dto) {
        Integer userId = currentUserId();
        if (userId == null) {
            return error(401, "请先登录");
        }
        String author = currentUsername(userId);
        if (skillService.findByNameAndOwner(dto.getName(), userId) != null) {
            return error(400, "已存在同名技能");
        }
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
        Skill created = skillService.createSkill(skill);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 0);
        response.put("message", "创建成功");
        response.put("data", toDto(created));
        return response;
    }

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

    private Map<String, Object> error(int code, String message) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("code", code);
        resp.put("message", message);
        return resp;
    }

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

    private String currentUsername(Integer userId) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated()) {
            Object principal = auth.getPrincipal();
            if (principal instanceof BackendUser user) {
                String name = user.getUsername();
                if (name != null && !name.isBlank()) {
                    return name;
                }
            }
        }
        return "员工" + userId;
    }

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
        dto.put("system_prompt", skill.getSystemPrompt());
        dto.put("overview", skill.getOverview());
        dto.put("catalog", parseCatalog(skill.getCatalog()));
        dto.put("content", skill.getContent());
        dto.put("example", skill.getExample());
        dto.put("owner_id", skill.getOwnerId());
        return dto;
    }

    private List<String> parseTags(String tags) {
        if (tags == null || tags.isBlank()) {
            return List.of();
        }
        return Arrays.stream(tags.split(","))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .toList();
    }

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

    public static class SkillDTO {
        private String name;
        private String description;
        private String tags;
        private String systemPrompt;
        private String overview;
        private String catalog;
        private String content;
        private String example;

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
    }
}
