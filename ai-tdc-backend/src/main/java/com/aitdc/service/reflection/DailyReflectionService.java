package com.aitdc.service.reflection;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Service;

import com.aitdc.dto.SkillJudgeResult;
import com.aitdc.mapper.ChatHistoryMapper;
import com.aitdc.mapper.ReflectionReportMapper;
import com.aitdc.model.ChatHistory;
import com.aitdc.model.ReflectionReport;
import com.aitdc.model.Skill;
import com.aitdc.service.SkillService;
import com.aitdc.service.feishu.FeishuService;
import com.aitdc.service.mcp.McpToolLogService;
import com.aitdc.vo.ToolTraceStat;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 每日自省服务：汇总全站问答与工具轨迹 → LLM 自省提炼 → 问题卡片 + 经验规则 + Skill 草稿 → 落库 + 飞书。
 *
 * <p>自省闭环（问题 → 归档 → 回流）：
 * <ol>
 *   <li><b>汇总</b>：统计昨日活跃用户数、提问量、工具调用失败率，拉取全站对话；</li>
 *   <li><b>提炼</b>：LLM 产出问题卡片（发现了什么/根因/处置动作/放到了哪里）、
 *       经验规则草稿（什么情况下直接怎么做）、Skill 草稿、工具优化建议；</li>
 *   <li><b>审核</b>：经验规则与 Skill 草稿经管理页人工采纳（draft→active/published）；</li>
 *   <li><b>回流</b>：active 经验规则注入对话 system prompt，AI 之后按触发条件直接执行。</li>
 * </ol></p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Service
public class DailyReflectionService {

    private static final Logger log = LoggerFactory.getLogger(DailyReflectionService.class);

    /** 自省输入对话的最大字符数（超出截断，控制 LLM token） */
    private static final int MAX_DIALOG_CHARS = 30000;
    /** 最多提炼的 FAQ 条数 */
    private static final int MAX_FAQ = 5;
    /** 最多产出的问题卡片数 */
    private static final int MAX_PROBLEM_CARDS = 5;
    /** 单次最多沉淀的经验规则数 */
    private static final int MAX_MEMORY_RULES = 5;
    /** 单次最多生成的 Skill 草稿数 */
    private static final int MAX_SKILL_DRAFTS = 3;
    /** 单次最多保留的工具优化建议条数 */
    private static final int MAX_TOOL_SUGGESTIONS = 3;
    /** 自省读取的消息条数上限 */
    private static final int REFLECT_MESSAGE_LIMIT = 2000;
    /** AI 生成草稿的作者名 */
    private static final String DRAFT_AUTHOR = "AI 自省";

    /** 手动自省执行标志：异步执行期间再点直接拒绝，防止重复跑 */
    private final AtomicBoolean manualReflecting = new AtomicBoolean(false);

    private final ChatHistoryMapper chatHistoryMapper;
    private final ReflectionReportMapper reflectionReportMapper;
    private final McpToolLogService mcpToolLogService;
    private final SkillService skillService;
    private final AgentMemoryService agentMemoryService;
    private final SkillJudgeService skillJudgeService;
    private final ChatClient chatClient;
    private final FeishuService feishuService;
    private final ObjectMapper objectMapper;

    /** LLM 请求级超时：2.0.1 中裸 chatClient 不显式设置会回退 60s，推理模型长调用被掐断 */
    private final Duration openaiTimeout;

    /** Spring 管理的调度线程池（复用 @Scheduled 的 taskScheduler，不自建线程池） */
    private final ThreadPoolTaskScheduler taskScheduler;

    public DailyReflectionService(ChatHistoryMapper chatHistoryMapper,
                                  ReflectionReportMapper reflectionReportMapper,
                                  McpToolLogService mcpToolLogService,
                                  SkillService skillService,
                                  AgentMemoryService agentMemoryService,
                                  SkillJudgeService skillJudgeService,
                                  ChatClient chatClient,
                                  FeishuService feishuService,
                                  ThreadPoolTaskScheduler taskScheduler,
                                  @Value("${spring.ai.openai.timeout:3600s}") Duration openaiTimeout) {
        this.chatHistoryMapper = chatHistoryMapper;
        this.reflectionReportMapper = reflectionReportMapper;
        this.mcpToolLogService = mcpToolLogService;
        this.skillService = skillService;
        this.agentMemoryService = agentMemoryService;
        this.skillJudgeService = skillJudgeService;
        this.chatClient = chatClient;
        this.feishuService = feishuService;
        this.taskScheduler = taskScheduler;
        this.openaiTimeout = openaiTimeout;
        this.objectMapper = new ObjectMapper();
    }

    /** 每日自省入口：汇总昨日的全站对话与工具轨迹 */
    public String runDailyReflection() {
        LocalDate dataDate = LocalDate.now().minusDays(1);
        return reflect(dataDate, dataDate.atStartOfDay(), LocalDate.now().atStartOfDay());
    }

    /**
     * 手动触发自省（管理接口）：提交后台异步执行，立即返回，不等 LLM 结果。
     * 与定时同口径总结昨天，同日期报告覆盖更新；跑完后落库并推送飞书。
     */
    public String runManualReflection() {
        // CAS 抢占执行标志，正在跑时再点直接拒绝
        if (!manualReflecting.compareAndSet(false, true)) {
            return "已有自省任务在执行中，请稍后再试";
        }

        taskScheduler.execute(() -> {
            try {
                String result = runDailyReflection();
                log.info("manual reflection finished, result={}", result);
            } catch (Exception e) {
                // 后台执行失败不抛给调度线程，只记日志（飞书不会推送，可通过再点一次重试）
                log.error("manual reflection failed", e);
            } finally {
                manualReflecting.set(false);
            }
        });
        return "自省任务已开始，完成后将更新报告列表并推送飞书";
    }

    /** 最近 N 天自省报告（管理页展示） */
    public List<ReflectionReport> listRecentReports(int limit) {
        return reflectionReportMapper.selectRecent(limit);
    }

    // ==================== 自省主流程：统计 → 提炼 → 沉淀 → 报告 → 推送 ====================

    private String reflect(LocalDate reportDate, LocalDateTime startTime, LocalDateTime endTime) {
        // 同日期已有报告则覆盖更新（定时与手动互不抢占，最后一次执行为准）
        ReflectionReport existing = reflectionReportMapper.selectByDate(reportDate);

        int activeUsers = chatHistoryMapper.selectActiveUserIds(startTime, endTime).size();
        int questionCount = chatHistoryMapper.countByRoleInRange(startTime, endTime, "user");
        if (questionCount == 0) {
            return reportDate + " 无用户提问，跳过自省";
        }

        List<ToolTraceStat> toolStats = mcpToolLogService.toolStats(startTime, endTime);
        List<ChatHistory> chats = chatHistoryMapper.selectByTimeRange(startTime, endTime, REFLECT_MESSAGE_LIMIT);
        String toolNames = toolStats.isEmpty() ? "（当日无工具调用）"
            : toolStats.stream().map(ToolTraceStat::toolName).distinct().collect(java.util.stream.Collectors.joining("、"));
        JsonNode insight = callLlmInsight(activeUsers, questionCount, buildToolStatsText(toolStats), buildDialogText(chats));

        List<Map<String, Object>> drafts = createSkillDrafts(insight.path("skill_drafts"), toolNames);
        int memoryRuleCount = createMemoryRules(insight.path("memory_rules"));

        ReflectionReport report = new ReflectionReport();
        report.setReportDate(reportDate);
        report.setActiveUsers(activeUsers);
        report.setQuestionCount(questionCount);
        report.setFaqJson(insight.path("faqs").toString());
        report.setSkillDraftsJson(toJsonString(drafts));
        report.setToolSuggestionsJson(insight.path("tool_suggestions").toString());
        report.setToolStatsJson(toJsonString(buildToolStatsRecords(toolStats)));
        report.setProblemCardsJson(insight.path("problem_cards").toString());
        if (existing != null) {
            report.setId(existing.getId());
            reflectionReportMapper.update(report);
        } else {
            reflectionReportMapper.insert(report);
        }

        boolean feishuSent = sendFeishuReport(report, drafts.size(), memoryRuleCount);
        if (feishuSent) {
            reflectionReportMapper.markFeishuSent(report.getId());
        }

        String result = "自省完成（" + (existing != null ? "覆盖更新" : "新增") + "）：活跃用户 " + activeUsers + "，提问 " + questionCount
            + "，问题卡片 " + insight.path("problem_cards").size()
            + "，经验规则草稿 " + memoryRuleCount
            + "，技能草稿 " + drafts.size()
            + "，飞书推送 " + (feishuSent ? "成功" : "未配置/失败");
        log.info("daily reflection done, date={}, {}", reportDate, result);
        return result;
    }

    /** 调用 LLM 从对话与工具轨迹中自省：问题卡片 / 经验规则 / FAQ / Skill 草稿 / 工具建议 */
    private JsonNode callLlmInsight(int activeUsers, int questionCount, String toolStatsText, String dialog) {
        String prompt = """
                你是 AI 助手系统的每日自省分析器。以下是系统近一日全站对话汇总（活跃用户 %d 人，提问 %d 条）与工具调用统计。
                请完成五件事：

                1. problem_cards：问题卡片（最多 %d 个）。找出今天最值得改进的问题，每个卡片包含：
                   title（一句话问题标题）、symptom（现象与证据，可引用失败率/重复提问等数据）、
                   root_cause（根因）、action（本次已做的处置动作）、destination（放到了哪里，如
                   "已生成经验规则草稿《xxx》，之后遇到 yyy 直接执行"/"已生成技能草稿 xxx"/"仅记录，待人工跟进"）。
                   若 memory_rules 或 skill_drafts 有产出，问题卡片的 destination 必须与之对应。
                2. memory_rules：经验规则草稿（最多 %d 条）。把"以后遇到什么情况就怎么做"的处置方式沉淀为规则：
                   title（规则标题）、content（规则内容：遇到什么情况按什么方式处理）、
                   trigger（触发条件：什么情况下直接按该规则执行）、
                   evidence（对话证据：支持该规则的对话原文片段，不超过 200 字，没有就输出空串）。
                   没有值得沉淀的就输出 []。
                3. faqs：聚类出最高频的问题（最多 %d 条），给出问题表述、出现次数、标准答案要点
                4. skill_drafts：识别"值得沉淀为可复用技能"的多步骤工作流。宁缺毋滥，默认输出 []，
                   仅当候选同时满足以下全部硬性条件才输出：
                   (a) 至少 3 步固定工具编排，步骤具体到工具名与关键参数，且包含分支或异常处理逻辑；
                   (b) 产出物可复用（固定格式的报告/文件/分析结论等），不是一次性问答；
                   (c) 当日对话中有确凿证据：至少 2 次同类请求走了相同流程（在 evidence 中引用对话证据）。
                   步骤中只能使用下方「工具调用统计」里出现过的工具名，禁止编造工具。
                   不满足硬性条件但仍有参考价值的候选，不要写成 skill，改写入 memory_rules
                   （content 开头加"升级候选："前缀），等待周度聚合升级为完整技能。
                   每个草稿包含：name（英文小写连字符，如 netease-weekly-report）、
                   description、tags（逗号分隔中文标签）、
                   content（SKILL.md 格式 Markdown：能力说明、前置条件、执行步骤（具体到工具名与参数）、
                   边界与异常处理、使用示例）、evidence（判定为 skill 的对话证据片段）。
                5. tool_suggestions：结合工具调用统计（失败率、参数缺失率）与用户反馈，给出工具优化建议，最多 %d 条；没有就输出 []

                只输出 JSON 对象，不要任何其他内容，格式：
                {"problem_cards":[{"title":"...","symptom":"...","root_cause":"...","action":"...","destination":"..."}],
                 "memory_rules":[{"title":"...","content":"...","trigger":"...","evidence":"..."}],
                 "faqs":[{"question":"...","count":3,"summary":"..."}],
                 "skill_drafts":[{"name":"...","description":"...","tags":"...","content":"...","example":"...","evidence":"..."}],
                 "tool_suggestions":[{"tool":"...","issue":"...","suggestion":"..."}]}

                工具调用统计：
                %s

                对话内容：
                %s
                """.formatted(activeUsers, questionCount, MAX_PROBLEM_CARDS, MAX_MEMORY_RULES,
                    MAX_FAQ, MAX_TOOL_SUGGESTIONS, toolStatsText, dialog);

        // 请求级显式设置 timeout：推理模型总结 30k 字符对话耗时可达数分钟，
        // 裸 chatClient 不设置会回退 60s 被 OkHttp 掐断（自省失败丢报告的根因）
        String response = chatClient.prompt().user(prompt)
            .options(OpenAiChatOptions.builder().timeout(openaiTimeout))
            .call().content();
        return parseJsonObject(response);
    }

    /**
     * Skill 草稿落库（带 Judge 质量门禁）：总分 ≥14 保留为草稿，8~13 降级为经验规则，&lt;8 丢弃。
     * 评审调用失败（total=0）按降级保守处理，不直接进 Skill 库。
     */
    private List<Map<String, Object>> createSkillDrafts(JsonNode drafts, String toolNames) {
        List<Map<String, Object>> created = new ArrayList<>();
        for (JsonNode item : drafts) {
            if (created.size() >= MAX_SKILL_DRAFTS) {
                break;
            }
            String name = item.path("name").asText("").trim();
            String description = item.path("description").asText("").trim();
            // 名称或描述为空、名称与现有技能重复的草稿直接丢弃
            if (name.isEmpty() || description.isEmpty() || skillService.findByName(name) != null) {
                continue;
            }

            String content = item.path("content").asText("");
            SkillJudgeResult judge = skillJudgeService.judge(name, description, content, toolNames);

            // 处置记录随自省报告落库，审核人有据可查
            Map<String, Object> record = new LinkedHashMap<>();
            record.put("name", name);
            record.put("description", description);
            record.put("judge_score", judge.total());
            record.put("judge_reason", judge.reason());

            // 总分不足 8 分：质量太差直接丢弃
            if (judge.total() < SkillJudgeService.DOWNGRADE_SCORE) {
                record.put("disposition", "dropped");
                created.add(record);
                continue;
            }
            // 总分 8~13（含评审失败）：降级为经验规则草稿，content 加"升级候选"前缀，等待周度聚合升级
            if (judge.total() < SkillJudgeService.PASS_SCORE) {
                boolean saved = agentMemoryService.createDraft(name, "升级候选：" + description,
                    "", null, evidenceJson(item));
                record.put("disposition", saved ? "downgraded_to_memory" : "duplicate");
                created.add(record);
                continue;
            }

            Skill draft = new Skill();
            draft.setName(name);
            draft.setDescription(description);
            draft.setAuthor(DRAFT_AUTHOR);
            draft.setTags(item.path("tags").asText(""));
            draft.setContent(content);
            draft.setExample(item.path("example").asText(""));
            draft.setStatus(Skill.STATUS_DRAFT);
            draft.setReviewScore(judge.total());
            skillService.createSkill(draft);

            record.put("skill_id", draft.getId());
            record.put("disposition", "skill_draft");
            created.add(record);
        }
        return created;
    }

    /** 把 LLM 输出的经验规则落库为草稿（按标题查重，重名跳过；对话证据存入 materials 供周度升级） */
    private int createMemoryRules(JsonNode rules) {
        int created = 0;
        for (JsonNode item : rules) {
            if (created >= MAX_MEMORY_RULES) {
                break;
            }
            String title = item.path("title").asText("").trim();
            String content = item.path("content").asText("").trim();
            if (title.isEmpty() || content.isEmpty()) {
                continue;
            }
            if (agentMemoryService.createDraft(title, content, item.path("trigger").asText("").trim(),
                    null, evidenceJson(item))) {
                created++;
            }
        }
        return created;
    }

    /** 把对话证据片段包装为 JSON 数组字符串（materials 素材列的存储格式，失败返回空数组） */
    private String evidenceJson(JsonNode item) {
        try {
            return objectMapper.writeValueAsString(List.of(item.path("evidence").asText("")));
        } catch (Exception e) {
            return "[]";
        }
    }

    /** 把工具统计聚合成喂给 LLM 的文本（只保留调用量 Top10 与有失败的） */
    private String buildToolStatsText(List<ToolTraceStat> toolStats) {
        if (toolStats.isEmpty()) {
            return "（当日无工具调用记录）";
        }
        StringBuilder text = new StringBuilder();
        for (ToolTraceStat stat : toolStats) {
            text.append("- ").append(stat.toolName())
                .append("：调用 ").append(stat.totalCalls())
                .append(" 次，失败 ").append(stat.failedCalls())
                .append(" 次（").append(stat.failureRate()).append("%），平均耗时 ")
                .append(Math.round(stat.avgDurationMs())).append(" ms\n");
        }
        return text.toString();
    }

    /** 把工具统计转为落库用的紧凑 JSON 记录列表 */
    private List<Map<String, Object>> buildToolStatsRecords(List<ToolTraceStat> toolStats) {
        List<Map<String, Object>> records = new ArrayList<>();
        for (ToolTraceStat stat : toolStats) {
            Map<String, Object> record = new LinkedHashMap<>();
            record.put("tool", stat.toolName());
            record.put("calls", stat.totalCalls());
            record.put("failed", stat.failedCalls());
            record.put("failure_rate", stat.failureRate());
            record.put("avg_ms", Math.round(stat.avgDurationMs()));
            records.add(record);
        }
        return records;
    }

    /** 组装并推送飞书自省日报（未配置 notify-email 时记日志跳过） */
    private boolean sendFeishuReport(ReflectionReport report, int skillDraftCount, int memoryRuleCount) {
        StringBuilder text = new StringBuilder();
        text.append("【AI-TDC 每日自省报告】").append(report.getReportDate()).append("\n");
        text.append("活跃用户：").append(report.getActiveUsers())
            .append("，提问：").append(report.getQuestionCount()).append("\n");

        appendProblemCards(text, report.getProblemCardsJson());
        appendFaqSummary(text, report.getFaqJson());

        text.append("沉淀去向：经验规则草稿 ").append(memoryRuleCount)
            .append(" 条，技能草稿 ").append(skillDraftCount)
            .append(" 个（均待审核后生效）\n");

        try {
            feishuService.sendNotification(text.toString());
            return true;
        } catch (Exception e) {
            // 未配置飞书或推送失败不阻断自省主流程
            log.warn("reflection feishu report not sent: {}", e.getMessage());
            return false;
        }
    }

    /** 飞书报告追加问题卡片段 */
    private void appendProblemCards(StringBuilder text, String problemCardsJson) {
        JsonNode cards = parseJsonArray(problemCardsJson);
        if (!cards.isArray() || cards.isEmpty()) {
            text.append("今日问题卡片：无\n");
            return;
        }
        text.append("今日问题卡片：\n");
        for (int i = 0; i < cards.size(); i++) {
            JsonNode card = cards.get(i);
            text.append(i + 1).append(". ").append(card.path("title").asText()).append("\n");
            text.append("   现象：").append(card.path("symptom").asText()).append("\n");
            text.append("   根因：").append(card.path("root_cause").asText()).append("\n");
            text.append("   处置：").append(card.path("action").asText()).append("\n");
            text.append("   去向：").append(card.path("destination").asText()).append("\n");
        }
    }

    /** 飞书报告追加高频问题摘要段 */
    private void appendFaqSummary(StringBuilder text, String faqJson) {
        JsonNode faqArray = parseJsonArray(faqJson);
        if (!faqArray.isArray() || faqArray.isEmpty()) {
            return;
        }
        text.append("高频问题：\n");
        for (int i = 0; i < faqArray.size(); i++) {
            JsonNode faq = faqArray.get(i);
            text.append(i + 1).append(". ").append(faq.path("question").asText())
                .append("（").append(faq.path("count").asInt(1)).append("次）\n");
        }
    }

    /** 把对话列表拼成文本（只保留 user/assistant 的文字，超长截断） */
    private String buildDialogText(List<ChatHistory> chats) {
        StringBuilder dialog = new StringBuilder();
        for (ChatHistory chat : chats) {
            if (chat.getContent() == null || chat.getContent().getText() == null) {
                continue;
            }
            String role = "assistant".equals(chat.getRole()) ? "助手" : "用户";
            dialog.append(role).append(": ").append(chat.getContent().getText()).append("\n");
            if (dialog.length() >= MAX_DIALOG_CHARS) {
                return dialog.substring(0, MAX_DIALOG_CHARS);
            }
        }
        return dialog.toString();
    }

    private JsonNode parseJsonObject(String llmResponse) {
        try {
            return objectMapper.readTree(stripCodeFence(llmResponse));
        } catch (Exception e) {
            log.warn("reflection LLM output parse failed: {}", e.getMessage());
            return objectMapper.createObjectNode();
        }
    }

    private JsonNode parseJsonArray(String json) {
        try {
            return objectMapper.readTree(json == null ? "[]" : json);
        } catch (Exception e) {
            return objectMapper.createArrayNode();
        }
    }

    /** 序列化为 JSON 字符串（失败返回空数组） */
    private String toJsonString(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return "[]";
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
