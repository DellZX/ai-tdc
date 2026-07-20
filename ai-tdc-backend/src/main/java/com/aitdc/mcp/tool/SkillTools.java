package com.aitdc.mcp.tool;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.context.AuthContextHolder;
import com.aitdc.model.Skill;
import com.aitdc.service.SkillService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

@Component
public class SkillTools {

    private final SkillService skillService;
    private final ObjectMapper objectMapper;

    public SkillTools(SkillService skillService) {
        this.skillService = skillService;
        this.objectMapper = new ObjectMapper();
    }

    @Tool(description = "搜索公开技能，匹配技能名称、标签或描述。返回技能列表供用户选择安装。")
    public String findSkills(
            @ToolParam(description = "搜索关键词，匹配技能名称/标签/描述，为空则返回下载量Top10") String keyword) {
        List<Skill> skills;
        if (keyword == null || keyword.isBlank()) {
            skills = skillService.searchPublic(null);
        } else {
            skills = skillService.searchPublic(keyword);
        }
        List<Map<String, Object>> result = skills.stream().map(s -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", s.getId());
            item.put("name", s.getName());
            item.put("description", s.getDescription());
            item.put("author", s.getAuthor());
            item.put("tags", s.getTags());
            item.put("downloads", s.getDownloads());
            return item;
        }).toList();
        try {
            String json = objectMapper.writeValueAsString(result);
            return json + "\n\n使用说明：找到需要的技能后，调用 installSkill 并传入技能ID即可安装。";
        } catch (JsonProcessingException e) {
            return "{\"error\":\"序列化失败\"}";
        }
    }

    @Tool(description = "安装指定技能到当前用户。安装后即可在对话中使用该技能的能力。")
    public String installSkill(
            @ToolParam(description = "要安装的技能ID") Long skillId) {
        Integer userId = AuthContextHolder.getUserId();
        if (userId == null) {
            return "请先登录";
        }
        Skill skill = skillService.getSkillById(skillId);
        if (skill == null) {
            return "技能不存在";
        }
        boolean installed = skillService.installSkill(skillId, userId);
        if (installed) {
            return "已安装技能：" + skill.getName();
        } else {
            return "你已安装过该技能";
        }
    }
}
