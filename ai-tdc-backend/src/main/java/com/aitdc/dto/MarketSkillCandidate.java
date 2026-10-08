package com.aitdc.dto;

import java.util.List;
import java.util.Map;

/**
 * 市场技能候选：从 GitHub 白名单仓库拉取的一个 SKILL.md 及其同目录文件清单。
 *
 * @param repo           来源仓库（owner/repo）
 * @param sourceUrl      上游来源地址（GitHub 目录页，入库后做周度刷新去重键）
 * @param name           技能名（取目录名）
 * @param description    描述（SKILL.md frontmatter，解析失败为空串）
 * @param content        SKILL.md 全文
 * @param siblingFiles   同目录其余文件相对路径（结构安全检查用）
 * @param scriptContents 文本脚本内容（相对路径 → 全文，供脚本内容安检与 LLM 复核；未拉取到的不在 map 中）
 * @param stars          源仓库 star 数（市场热度）
 *
 * @author ai-tdc
 * @date 2026-09-23
 */
public record MarketSkillCandidate(String repo, String sourceUrl, String name, String description,
                                   String content, List<String> siblingFiles,
                                   Map<String, String> scriptContents, Integer stars) {
}
