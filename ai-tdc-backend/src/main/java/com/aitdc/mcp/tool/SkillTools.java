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

/**
 * Skill 技能工具: 搜索/安装(市场) + 按需读取(渐进式披露)。
 *
 * <p>渐进式披露三层: L0 索引由 systemPrompt 注入(名称+描述),
 * L2 正文由 readSkill 按需拉取, L3 附件由 readSkillFile 按 SKILL.md 引用拉取。
 * 模型禁止凭描述猜测技能内容, 必须先读正文再作答。</p>
 *
 * @author ai-tdc
 */
@Component
public class SkillTools {

    /** 单文件返回上限 32KB, 超出截断并提示缩小范围 */
    private static final int MAX_FILE_CHARS = 32 * 1024;
    /** L3 附件允许的路径前缀 */
    private static final List<String> ALLOWED_PATH_PREFIXES = List.of("references/", "assets/", "scripts/");
    /** L3 附件允许的扩展名(与 SkillPackageService 上传白名单一致) */
    private static final List<String> ALLOWED_EXTS = List.of(
        "md", "txt", "json", "yaml", "yml", "py", "js", "ts", "sh"
    );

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

    @Tool(description = "读取已生效技能(SKILL)的完整正文。当系统提示「可用技能」列表中某个技能的"
        + "适用场景与当前用户问题匹配时（涉及选表/口径、某业务域数据分析流程、报告规范等），"
        + "必须先调用本工具获取正文再作答。禁止仅凭技能名称与描述猜测技能内容。")
    public String readSkill(
            @ToolParam(description = "技能名称，必须与「可用技能」列表中的名称完全一致") String skillName) {
        Integer userId = AuthContextHolder.getUserId();
        Skill skill = skillService.resolveReadableSkillByName(userId, skillName);
        if (skill == null) {
            return "未找到可读技能「" + skillName + "」。当前可用技能：" + buildAvailableSkillNames();
        }
        // 正文优先取 SKILL.md 入口文件内容, 其次取 content 列(页面手工创建无文件包的技能)
        String body = skillService.readSkillEntryContent(skill.getId());
        if (body == null || body.isBlank()) {
            body = skill.getContent();
        }
        if (body == null || body.isBlank()) {
            return "技能「" + skill.getName() + "」暂无正文内容。";
        }
        // 渐进指引: 正文提到 references/ 分域细则时, 引导模型先列清单再按需读取, 禁止无差别预加载
        return body + "\n\n[系统提示] 以上为技能正文。若正文中引用了 references/ 等附属文件, "
            + "先调用 listSkillFiles 确认路径, 再按需调用 readSkillFile 读取, 禁止一次性预加载全部文件。";
    }

    @Tool(description = "列出某个技能包含的附属文件清单（路径+说明）。当 SKILL.md 正文中"
        + "提到需要查看 references/ 下分域细则时，先用本工具确认文件路径。")
    public String listSkillFiles(
            @ToolParam(description = "技能名称") String skillName) {
        Integer userId = AuthContextHolder.getUserId();
        Skill skill = skillService.resolveReadableSkillByName(userId, skillName);
        if (skill == null) {
            return "未找到可读技能「" + skillName + "」。当前可用技能：" + buildAvailableSkillNames();
        }
        List<Map<String, Object>> files = skillService.listSkillFilesBrief(skill.getId());
        if (files.isEmpty()) {
            return "技能「" + skill.getName() + "」没有任何附属文件，全部内容都在 SKILL.md 正文中。";
        }
        try {
            return "技能「" + skill.getName() + "」的文件清单：\n" + objectMapper.writeValueAsString(files);
        } catch (JsonProcessingException e) {
            return "{\"error\":\"序列化失败\"}";
        }
    }

    @Tool(description = "读取技能附属文件内容（分域细则/参考资料）。仅当 SKILL.md 正文"
        + "明确引用某文件、且当前任务确需该细节时调用；禁止无差别预加载全部文件。")
    public String readSkillFile(
            @ToolParam(description = "技能名称") String skillName,
            @ToolParam(description = "文件相对路径，如 references/play-log-tables.md") String filePath) {
        Integer userId = AuthContextHolder.getUserId();
        Skill skill = skillService.resolveReadableSkillByName(userId, skillName);
        if (skill == null) {
            return "未找到可读技能「" + skillName + "」。当前可用技能：" + buildAvailableSkillNames();
        }
        // 硬规则1: 路径必须以 references/ assets/ scripts/ 开头, 扩展名在白名单内, 且禁止路径穿越
        if (!isSafeFilePath(filePath)) {
            return "非法文件路径「" + filePath + "」：仅允许读取 references/、assets/、scripts/ 下的 "
                + ALLOWED_EXTS + " 文件。";
        }
        String content = skillService.readSkillFileContent(skill.getId(), filePath);
        // 上传 ZIP 时 relative_path 可能带根目录前缀, 精确匹配未命中时按路径后缀兜底匹配
        if (content == null) {
            content = skillService.readSkillFileContentBySuffix(skill.getId(), filePath);
        }
        // 硬规则3: 文件不存在时带回真实清单, 减少模型反复重试
        if (content == null) {
            return "技能「" + skill.getName() + "」下没有文件「" + filePath + "」。可用文件："
                + buildSkillFileNames(skill.getId());
        }
        // 硬规则2: 单文件返回上限 32KB, 超出截断
        if (content.length() > MAX_FILE_CHARS) {
            return content.substring(0, MAX_FILE_CHARS)
                + "\n\n[系统提示] 内容过大已截断（原始 " + content.length() + " 字符，上限 " + MAX_FILE_CHARS
                + "）。请缩小关注范围，换更精确的问题或指定小节。";
        }
        return content;
    }

    /** 当前用户可用技能名称列表(读取失败时带回, 引导模型改用正确名称) */
    private String buildAvailableSkillNames() {
        List<Skill> available = skillService.listAvailableSkillIndex(AuthContextHolder.getUserId(), 15);
        if (available.isEmpty()) {
            return "（无）";
        }
        return available.stream()
            .map(s -> s.getName() + (Boolean.TRUE.equals(s.getIsGlobal()) ? "（内置）" : ""))
            .reduce((a, b) -> a + "、" + b)
            .orElse("（无）");
    }

    /** 技能可用文件路径列表(路径不存在时带回) */
    private String buildSkillFileNames(Long skillId) {
        List<Map<String, Object>> files = skillService.listSkillFilesBrief(skillId);
        if (files.isEmpty()) {
            return "（无附属文件）";
        }
        return files.stream()
            .map(f -> String.valueOf(f.get("relative_path")))
            .reduce((a, b) -> a + "、" + b)
            .orElse("（无附属文件）");
    }

    /** 校验 L3 附件路径: 前缀白名单 + 扩展名白名单 + 禁止路径穿越与绝对路径 */
    private static boolean isSafeFilePath(String filePath) {
        if (filePath == null || filePath.isBlank()) {
            return false;
        }
        String path = filePath.trim().replace('\\', '/');
        if (path.startsWith("/") || path.contains("..")) {
            return false;
        }
        boolean prefixOk = ALLOWED_PATH_PREFIXES.stream().anyMatch(path::startsWith);
        if (!prefixOk) {
            return false;
        }
        int dotIdx = path.lastIndexOf('.');
        if (dotIdx < 0) {
            return false;
        }
        return ALLOWED_EXTS.contains(path.substring(dotIdx + 1).toLowerCase());
    }
}
