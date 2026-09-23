package com.aitdc.service.reflection;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

import com.aitdc.dto.SkillJudgeResult;
import com.aitdc.model.AgentMemory;
import com.aitdc.model.Skill;
import com.aitdc.service.SkillService;
import com.aitdc.service.feishu.FeishuService;
import com.aitdc.service.mcp.McpToolLogService;
import com.aitdc.vo.ToolTraceStat;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 周度累积升级服务：把每日自省沉淀的简单经验规则（含"升级候选"）聚合升值为完整 Skill。
 *
 * <p>升级闭环（简单内容不丢弃，攒素材等待聚合）：
 * <ol>
 *   <li><b>候选</b>：拉取全部 draft + active 经验规则，不足 {@link #MIN_CANDIDATE_RULES} 条跳过；</li>
 *   <li><b>聚类</b>：LLM 把同主题 ≥3 条的规则组聚合，生成完整 SKILL.md 草稿；</li>
 *   <li><b>门禁</b>：过 {@link SkillJudgeService} 四维评分，≥{@link SkillJudgeService#PASS_SCORE}
 *       才落库为 Skill 草稿，评分不足的规则保留原状等待下周素材；</li>
 *   <li><b>归档</b>：成功升级的规则组 archive（不再注入 system prompt，出处已在 Skill 正文）。</li>
 * </ol></p>
 *
 * @author ai-tdc
 * @date 2026-09-23
 */
@Service
public class SkillUpgradeService {

    private static final Logger log = LoggerFactory.getLogger(SkillUpgradeService.class);

    /** 聚类升级的最低候选规则数：不足则本周跳过 */
    private static final int MIN_CANDIDATE_RULES = 3;
    /** 同一主题组内至少包含的规则条数（少于该数不值得升级为 Skill） */
    private static final int MIN_GROUP_SIZE = 3;
    /** 单周最多升级的 Skill 数 */
    private static final int MAX_UPGRADES_PER_RUN = 3;
    /** 喂给 LLM 的规则素材最大字符数（超出截断，控制 token） */
    private static final int MAX_RULES_TEXT_CHARS = 20000;
    /** 升级草稿的作者名 */
    private static final String UPGRADE_AUTHOR = "周度聚合升级";

    private final AgentMemoryService agentMemoryService;
    private final SkillJudgeService skillJudgeService;
    private final SkillService skillService;
    private final McpToolLogService mcpToolLogService;
    private final ChatClient chatClient;
    private final FeishuService feishuService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public SkillUpgradeService(AgentMemoryService agentMemoryService,
                               SkillJudgeService skillJudgeService,
                               SkillService skillService,
                               McpToolLogService mcpToolLogService,
                               ChatClient chatClient,
                               FeishuService feishuService) {
        this.agentMemoryService = agentMemoryService;
        this.skillJudgeService = skillJudgeService;
        this.skillService = skillService;
        this.mcpToolLogService = mcpToolLogService;
        this.chatClient = chatClient;
        this.feishuService = feishuService;
    }

    /** 周度升级入口（SkillUpgradeJob 每周一凌晨调用，也可手动触发） */
    public String runWeeklyUpgrade() {
        // 阶段①②：查询候选规则与近 7 天真实工具清单
        List<AgentMemory> rules = agentMemoryService.listByStatusAll();
        if (rules.size() < MIN_CANDIDATE_RULES) {
            String result = "候选经验规则仅 " + rules.size() + " 条（不足 " + MIN_CANDIDATE_RULES + "），本周跳过升级";
            log.info("weekly skill upgrade skipped: {}", result);
            return result;
        }
        String toolNames = loadRecentToolNames();

        // 阶段③：LLM 聚类同主题规则组并生成完整草稿
        JsonNode groups = callLlmCluster(buildRulesText(rules), toolNames);

        // 阶段④：Judge 门禁 + 落库 + 归档 + 推送
        List<Map<String, Object>> outcomes = promoteClusteredSkills(groups, toolNames);
        sendFeishuSummary(rules.size(), outcomes);

        long upgraded = outcomes.stream().filter(o -> "upgraded".equals(o.get("disposition"))).count();
        String result = "周度升级完成：候选规则 " + rules.size() + " 条，聚类组 " + outcomes.size()
            + " 个，成功升级 Skill 草稿 " + upgraded + " 个（均待人工审核）";
        log.info("weekly skill upgrade done, {}", result);
        return result;
    }

    // ==================== 四段分层：候选查询 → LLM 聚类 → 门禁入库 → 通知 ====================

    /** 近 7 天真实工具名清单（Skill 正文步骤只允许引用这些工具，防编造） */
    private String loadRecentToolNames() {
        LocalDateTime end = LocalDateTime.now();
        List<ToolTraceStat> toolStats = mcpToolLogService.toolStats(end.minusDays(7), end);
        if (toolStats.isEmpty()) {
            return "（近 7 天无工具调用）";
        }
        return toolStats.stream().map(ToolTraceStat::toolName).distinct()
            .collect(java.util.stream.Collectors.joining("、"));
    }

    /** 把候选规则拼成 LLM 输入文本（带 id 供聚类结果回指，超长截断） */
    private String buildRulesText(List<AgentMemory> rules) {
        StringBuilder text = new StringBuilder();
        for (AgentMemory rule : rules) {
            text.append("- [id=").append(rule.getId()).append("][status=").append(rule.getStatus()).append("] ")
                .append(rule.getTitle()).append("：").append(rule.getContent());
            if (rule.getTriggerDesc() != null && !rule.getTriggerDesc().isBlank()) {
                text.append("（触发条件：").append(rule.getTriggerDesc()).append("）");
            }
            text.append("\n");
            if (text.length() >= MAX_RULES_TEXT_CHARS) {
                return text.substring(0, MAX_RULES_TEXT_CHARS);
            }
        }
        return text.toString();
    }

    /** LLM 聚类：同主题 ≥3 条规则组生成完整 SKILL.md 草稿，宁缺毋滥默认输出 [] */
    private JsonNode callLlmCluster(String rulesText, String toolNames) {
        String prompt = """
                你是 Skill 聚合升级器。下面是系统一周内沉淀的经验规则（含每日自省的"升级候选"）。
                请把同主题且相互关联 ≥%d 条的规则组聚合，升值为完整的可复用技能草稿。要求：

                1. 只聚合主题真正相同、合并后能形成完整工作流的规则组；凑不够 %d 条一组的不要强行输出，宁缺毋滥，默认输出 []。
                2. content 必须是完整 SKILL.md 格式 Markdown：能力说明、前置条件、执行步骤（具体到工具名与参数）、
                   边界与异常处理、使用示例。步骤只能使用下方「可用工具清单」里的工具名，禁止编造工具。
                3. rule_ids 填该组消耗的规则 id 列表；评分不足被驳回时这些规则会保留，下周继续攒素材。

                只输出 JSON 对象，不要任何其他内容，格式：
                {"groups":[{"name":"英文小写连字符","description":"一句话描述","tags":"逗号分隔中文标签",
                 "content":"SKILL.md 全文","example":"使用示例","rule_ids":[1,2,3]}]}

                可用工具清单：
                %s

                经验规则：
                %s
                """.formatted(MIN_GROUP_SIZE, MIN_GROUP_SIZE, toolNames, rulesText);

        String response = chatClient.prompt().user(prompt).call().content();
        return parseJsonObject(response);
    }

    /** 门禁+入库：Judge ≥14 分的组落库为 Skill 草稿并归档源规则，不足分的组保留规则 */
    private List<Map<String, Object>> promoteClusteredSkills(JsonNode groups, String toolNames) {
        List<Map<String, Object>> outcomes = new ArrayList<>();
        for (JsonNode group : groups.path("groups")) {
            if (outcomes.size() >= MAX_UPGRADES_PER_RUN) {
                break;
            }
            List<Long> ruleIds = parseRuleIds(group.path("rule_ids"));
            // 组内规则数不足阈值或 id 非法：跳过，不动源规则
            if (ruleIds.size() < MIN_GROUP_SIZE) {
                continue;
            }
            String name = group.path("name").asText("").trim();
            String description = group.path("description").asText("").trim();
            if (name.isEmpty() || description.isEmpty() || skillService.findByName(name) != null) {
                continue;
            }

            SkillJudgeResult judge = skillJudgeService.judge(name, description,
                group.path("content").asText(""), toolNames);
            Map<String, Object> record = new LinkedHashMap<>();
            record.put("name", name);
            record.put("rule_ids", ruleIds);
            record.put("judge_score", judge.total());
            record.put("judge_reason", judge.reason());

            // 评分不足（含评审失败 total=0）：源规则保留，等待下周更多素材
            if (judge.total() < SkillJudgeService.PASS_SCORE) {
                record.put("disposition", "kept_as_rules");
                outcomes.add(record);
                continue;
            }

            Skill draft = new Skill();
            draft.setName(name);
            draft.setDescription(description);
            draft.setAuthor(UPGRADE_AUTHOR);
            draft.setTags(group.path("tags").asText(""));
            draft.setContent(group.path("content").asText(""));
            draft.setExample(group.path("example").asText(""));
            draft.setStatus(Skill.STATUS_DRAFT);
            draft.setReviewScore(judge.total());
            skillService.createSkill(draft);

            // 升级成功后归档源规则（不再注入 prompt，内容已并入 Skill 正文）
            int archived = 0;
            for (Long ruleId : ruleIds) {
                if (agentMemoryService.archive(ruleId)) {
                    archived++;
                }
            }
            record.put("skill_id", draft.getId());
            record.put("archived_rules", archived);
            record.put("disposition", "upgraded");
            outcomes.add(record);
        }
        return outcomes;
    }

    /** 聚类结果中的 rule_ids 解析为 Long 列表（非法元素忽略） */
    private List<Long> parseRuleIds(JsonNode ids) {
        List<Long> result = new ArrayList<>();
        for (JsonNode id : ids) {
            long value = id.asLong(0);
            if (value > 0) {
                result.add(value);
            }
        }
        return result;
    }

    /** 推送飞书周度升级摘要（未配置或失败不阻断主流程） */
    private void sendFeishuSummary(int candidateCount, List<Map<String, Object>> outcomes) {
        StringBuilder text = new StringBuilder();
        text.append("【AI-TDC 周度 Skill 升级报告】\n");
        text.append("候选经验规则：").append(candidateCount).append(" 条，聚类组：").append(outcomes.size()).append(" 个\n");
        for (Map<String, Object> outcome : outcomes) {
            text.append("- ").append(outcome.get("name"))
                .append("：Judge ").append(outcome.get("judge_score")).append(" 分，")
                .append("upgraded".equals(outcome.get("disposition")) ? "已升级为技能草稿" : "评分不足，规则保留")
                .append("\n");
        }
        try {
            feishuService.sendNotification(text.toString());
        } catch (Exception e) {
            log.warn("weekly upgrade feishu summary not sent: {}", e.getMessage());
        }
    }

    /** 解析 LLM 输出 JSON（失败返回空对象，主流程按"无聚类组"处理） */
    private JsonNode parseJsonObject(String llmResponse) {
        try {
            return objectMapper.readTree(stripCodeFence(llmResponse));
        } catch (Exception e) {
            log.warn("weekly upgrade LLM output parse failed: {}", e.getMessage());
            return objectMapper.createObjectNode();
        }
    }

    /** 去掉 LLM 输出可能包裹的 ```json ... ``` 围栏 */
    private String stripCodeFence(String text) {
        if (text == null) {
            return "";
        }
        String trimmed = text.trim();
        if (trimmed.startsWith("```")) {
            int firstLineEnd = trimmed.indexOf('\n');
            int lastFence = trimmed.lastIndexOf("```");
            if (firstLineEnd > 0 && lastFence > firstLineEnd) {
                return trimmed.substring(firstLineEnd + 1, lastFence).trim();
            }
        }
        return trimmed;
    }
}
