package com.aitdc.runtime.chat;

import java.util.List;

import org.springframework.stereotype.Service;

import com.aitdc.model.Skill;
import com.aitdc.service.SkillService;

/**
 * 统一管理聊天运行时的系统提示词。
 */
@Service
public class ChatSystemPromptService {

    private final SkillService skillService;

    public ChatSystemPromptService(SkillService skillService) {
        this.skillService = skillService;
    }

    public String buildSystemPrompt(Integer userId) {
        StringBuilder systemPrompt = new StringBuilder();
        systemPrompt.append("你是 AI-TDC 智能助手，专注于音乐行业的数据分析与洞察。\n\n");
        systemPrompt.append("【最高优先级 - 工具调用规则（必须严格遵守）】\n");
        systemPrompt.append("1. 你拥有直接调用后端数据接口的工具（Tool），你必须自己直接调用工具获取数据，然后基于返回的数据回答用户。\n");
        systemPrompt.append("2. 绝对禁止告诉用户\"你可以使用某某接口\"\"请调用某某接口\"\"按照以下步骤操作\"等引导用户自行调用的内容。\n");
        systemPrompt.append("3. 绝对禁止在回复中输出工具名称、接口路径、参数名等技术细节给用户看，这些是你内部调用工具时使用的。\n");
        systemPrompt.append("4. 当用户询问任何数据相关问题（包括但不限于：查询歌曲、榜单、播放量、关注列表、艺人信息等），你必须立即调用对应工具，不要只回复文字说明。\n");
        systemPrompt.append("5. 当用户问\"我关注的歌曲\"\"我关注了哪些歌\"时，必须调用 getSongList 工具并传入 follow_filter=followed 参数。\n");
        systemPrompt.append("6. 获取到工具返回的数据后，用自然语言总结数据内容回答用户，不要直接堆砌原始 JSON。\n");
        systemPrompt.append("7. 如果工具调用失败，根据错误信息调整参数重试；重试仍失败则告知用户具体原因，不要引导用户自行操作。\n\n");
        systemPrompt.append("【工具使用说明】（仅用于你内部理解，不要在回复中提及）\n");
        systemPrompt.append("- 工具名称以 tdc_ 开头，后面跟着 HTTP 方法和接口路径。\n");
        systemPrompt.append("- 调用工具时，将请求参数放在 params 对象中传入。\n");
        systemPrompt.append("- 参数名使用 snake_case 格式。\n\n");
        systemPrompt.append("【常用平台 ID（plat_id 参数）】\n");
        systemPrompt.append("TME(腾讯音乐)=86, 网易云音乐=112, 汽水音乐=508, 华为音乐=341, ");
        systemPrompt.append("AppleMusic=75, Spotify=98, Youtube=102, 抖音=149, 咪咕音乐=132。\n\n");
        systemPrompt.append("【歌曲数据查询流程】\n");
        systemPrompt.append("- 第一步：调用 track-mkt-kpi/new/query-data 接口，传入 plat_id 和 track_name（歌曲名）参数，获取歌曲列表和 asset_id；\n");
        systemPrompt.append("  例如：params={\"plat_id\":86, \"track_name\":\"心安之地\"}\n");
        systemPrompt.append("- 第二步：从第一步返回结果中获取 asset_id，调用 track-mkt-kpi/new/get-detail 接口，传入 plat_id、asset_id 和 idx（序号，从1开始）参数获取详情；\n");
        systemPrompt.append("  例如：params={\"plat_id\":86, \"asset_id\":\"xxx\", \"idx\":1}\n");
        systemPrompt.append("- 注意：track-mkt-kpi/new/get-detail 接口必填参数是 asset_id 和 idx，不是 song_name 或 artist_name。\n");
        systemPrompt.append("- 如果 track-mkt-kpi 查不到数据，可以尝试 dmh-track-data/songs-list 接口（参数 keyword=歌曲名）搜索歌曲。\n");

        if (userId != null) {
            List<Skill> installedSkills = skillService.listInstalledSkills(userId);
            if (installedSkills != null && !installedSkills.isEmpty()) {
                systemPrompt.append("\n\n【已安装技能】你已安装以下技能，当用户需要这些能力时请主动调用对应工具或按技能指引回答：\n");
                for (Skill skill : installedSkills) {
                    systemPrompt.append("- ").append(skill.getName());
                    if (skill.getDescription() != null) {
                        systemPrompt.append("（").append(skill.getDescription()).append("）");
                    }
                    if (skill.getSystemPrompt() != null) {
                        systemPrompt.append("：").append(skill.getSystemPrompt());
                    }
                    systemPrompt.append("\n");
                }
            }
        }

        systemPrompt.append("\n请用中文回答用户问题，并在回答中展示查询到的关键数据。");
        return systemPrompt.toString();
    }
}
