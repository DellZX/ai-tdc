package com.aitdc.service.reflection;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Service;

import com.aitdc.dto.ReflectionQuestionStat;
import com.aitdc.dto.SkillJudgeResult;
import com.aitdc.mapper.AgentSessionEventMapper;
import com.aitdc.mapper.BackendUserMapper;
import com.aitdc.mapper.ChatHistoryMapper;
import com.aitdc.mapper.McpToolLogMapper;
import com.aitdc.mapper.ReflectionReportMapper;
import com.aitdc.model.AgentMemory;
import com.aitdc.model.AgentSessionEvent;
import com.aitdc.model.BackendUser;
import com.aitdc.model.ChatHistory;
import com.aitdc.model.McpToolLog;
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
    /**
     * 自省漏跑补采窗口（天）：每次任务先扫描最近 N 天缺口。
     * 服务在 03:00 前后重启/发版会导致当天调度丢失，仅靠单日执行会永久缺报告。
     */
    private static final int REFLECT_BACKFILL_DAYS = 10;
    /** 用户明细卡中单用户最多展示的问题条数（超出取最近的问题） */
    private static final int MAX_QUESTIONS_PER_USER_CARD = 20;
    /** 用户明细卡中单条问题文本截断长度 */
    private static final int QUESTION_TEXT_MAX = 60;
    /** AI 生成草稿的作者名 */
    private static final String DRAFT_AUTHOR = "AI 自省";

    /** 手动自省执行标志：异步执行期间再点直接拒绝，防止重复跑 */
    private final AtomicBoolean manualReflecting = new AtomicBoolean(false);
    /** user_cards_json 补列自愈是否已确认 */
    private volatile boolean schemaChecked = false;

    private final ChatHistoryMapper chatHistoryMapper;
    private final ReflectionReportMapper reflectionReportMapper;
    private final McpToolLogService mcpToolLogService;
    private final McpToolLogMapper mcpToolLogMapper;
    private final AgentSessionEventMapper agentSessionEventMapper;
    private final BackendUserMapper backendUserMapper;
    private final SkillService skillService;
    private final AgentMemoryService agentMemoryService;
    private final SkillJudgeService skillJudgeService;
    private final ChatClient chatClient;
    private final FeishuService feishuService;
    private final ObjectMapper objectMapper;
    /** 自愈补列用的 ai-tdc 数据源模板 */
    private final JdbcTemplate aiTdcJdbcTemplate;

    /** LLM 请求级超时：2.0.1 中裸 chatClient 不显式设置会回退 60s，推理模型长调用被掐断 */
    private final Duration openaiTimeout;

    /** Spring 管理的调度线程池（复用 @Scheduled 的 taskScheduler，不自建线程池） */
    private final ThreadPoolTaskScheduler taskScheduler;

    public DailyReflectionService(ChatHistoryMapper chatHistoryMapper,
                                  ReflectionReportMapper reflectionReportMapper,
                                  McpToolLogService mcpToolLogService,
                                  McpToolLogMapper mcpToolLogMapper,
                                  AgentSessionEventMapper agentSessionEventMapper,
                                  BackendUserMapper backendUserMapper,
                                  SkillService skillService,
                                  AgentMemoryService agentMemoryService,
                                  SkillJudgeService skillJudgeService,
                                  ChatClient chatClient,
                                  FeishuService feishuService,
                                  ThreadPoolTaskScheduler taskScheduler,
                                  @Qualifier("aiTdcJdbcTemplate") JdbcTemplate aiTdcJdbcTemplate,
                                  @Value("${spring.ai.openai.timeout:3600s}") Duration openaiTimeout) {
        this.chatHistoryMapper = chatHistoryMapper;
        this.reflectionReportMapper = reflectionReportMapper;
        this.mcpToolLogService = mcpToolLogService;
        this.mcpToolLogMapper = mcpToolLogMapper;
        this.agentSessionEventMapper = agentSessionEventMapper;
        this.backendUserMapper = backendUserMapper;
        this.skillService = skillService;
        this.agentMemoryService = agentMemoryService;
        this.skillJudgeService = skillJudgeService;
        this.chatClient = chatClient;
        this.feishuService = feishuService;
        this.taskScheduler = taskScheduler;
        this.aiTdcJdbcTemplate = aiTdcJdbcTemplate;
        this.openaiTimeout = openaiTimeout;
        this.objectMapper = new ObjectMapper();
    }

    /** ai_td_reflection_report 惰性补列：老库不含 user_cards_json，幂等补齐（失败只告警） */
    @EventListener(ApplicationReadyEvent.class)
    public void ensureSchemaColumns() {
        if (schemaChecked) {
            return;
        }
        synchronized (this) {
            if (schemaChecked) {
                return;
            }
            try {
                aiTdcJdbcTemplate.execute("ALTER TABLE ai_td_reflection_report ADD COLUMN IF NOT EXISTS user_cards_json TEXT");
                schemaChecked = true;
                log.info("ai_td_reflection_report 列结构确认/补齐完成");
            } catch (Exception e) {
                log.warn("ai_td_reflection_report 补列失败,自省报告用户明细可能落库报错", e);
            }
        }
    }

    /** 每日自省入口：汇总昨日的全站对话与工具轨迹 */
    public String runDailyReflection() {
        LocalDate today = LocalDate.now();
        List<String> results = new ArrayList<>();

        // 从最早到最新扫描补采窗口：只跑缺报告的日期，已有报告直接跳过，避免重复调用 LLM
        for (int daysAgo = REFLECT_BACKFILL_DAYS; daysAgo >= 1; daysAgo--) {
            LocalDate dataDate = today.minusDays(daysAgo);
            if (reflectionReportMapper.selectByDate(dataDate) != null) {
                continue;
            }
            results.add(reflect(dataDate, dataDate.atStartOfDay(), dataDate.plusDays(1).atStartOfDay()));
        }

        if (results.isEmpty()) {
            return "最近 " + REFLECT_BACKFILL_DAYS + " 天报告无缺失，跳过自省";
        }
        return String.join("；", results);
    }

    /**
     * 手动触发自省（管理接口）：提交后台异步执行，立即返回，不等 LLM 结果。
     * 固定重跑昨天（已有报告则覆盖更新），用于管理页手动刷新当日报告。
     */
    public String runManualReflection() {
        // CAS 抢占执行标志，正在跑时再点直接拒绝
        if (!manualReflecting.compareAndSet(false, true)) {
            return "已有自省任务在执行中，请稍后再试";
        }

        taskScheduler.execute(() -> {
            try {
                LocalDate dataDate = LocalDate.now().minusDays(1);
                String result = reflect(dataDate, dataDate.atStartOfDay(), dataDate.plusDays(1).atStartOfDay());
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

        // 用户名映射：对话标记与问题卡片归属都用（内部系统不脱敏）
        Map<Integer, String> userNames = buildUserNameMap(chats);
        // 用户明细卡：用户 → 问题 → 工具调用/失败/纠偏拦截（确定性聚合，不经 LLM）
        List<Map<String, Object>> userCards = buildUserCards(chats);
        // 已有 active 规则清单：注入 prompt 让 LLM 生成前先语义比对，重复的不入池（积压治理治本）
        String activeRulesText = buildActiveRulesText();

        String toolNames = toolStats.isEmpty() ? "（当日无工具调用）"
            : toolStats.stream().map(ToolTraceStat::toolName).distinct().collect(java.util.stream.Collectors.joining("、"));
        JsonNode insight = callLlmInsight(activeUsers, questionCount, buildToolStatsText(toolStats),
            buildDialogText(chats, userNames), activeRulesText);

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
        report.setUserCardsJson(toJsonString(userCards));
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
    private JsonNode callLlmInsight(int activeUsers, int questionCount, String toolStatsText,
                                    String dialog, String activeRulesText) {
        String prompt = """
                你是 AI 助手系统的每日自省分析器。以下是系统近一日全站对话汇总（活跃用户 %d 人，提问 %d 条）与工具调用统计。
                请完成五件事：

                1. problem_cards：问题卡片（最多 %d 个）。找出今天最值得改进的问题，每个卡片包含：
                   title（一句话问题标题）、symptom（现象与证据，可引用失败率/重复提问等数据）、
                   users（问题涉及的用户名数组，依据对话开头 [用户名] 标记判断，无法确定输出 []）、
                   root_cause（根因）、action（本次已做的处置动作）、destination（放到了哪里，如
                   "已生成经验规则草稿《xxx》，之后遇到 yyy 直接执行"/"已生成技能草稿 xxx"/
                   "已有规则《xxx》覆盖，未重复沉淀"/"仅记录，待人工跟进"）。
                   若 memory_rules 或 skill_drafts 有产出，问题卡片的 destination 必须与之对应。
                2. memory_rules：经验规则草稿（最多 %d 条）。把"以后遇到什么情况就怎么做"的处置方式沉淀为规则：
                   title（规则标题）、content（规则内容：遇到什么情况按什么方式处理）、
                   trigger（触发条件：什么情况下直接按该规则执行）、
                   evidence（对话证据：支持该规则的对话原文片段，不超过 200 字，没有就输出空串）。
                   生成前必须先与下方「已有规则清单」逐一比对：语义重复（同一处置方式换种说法）的禁止输出，
                   该情形在对应 problem_cards 的 destination 写"已有规则《标题》覆盖，未重复沉淀"；
                   只沉淀清单中没有的新处置行为。没有值得沉淀的就输出 []。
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
                {"problem_cards":[{"title":"...","symptom":"...","users":[],"root_cause":"...","action":"...","destination":"..."}],
                 "memory_rules":[{"title":"...","content":"...","trigger":"...","evidence":"..."}],
                 "faqs":[{"question":"...","count":3,"summary":"..."}],
                 "skill_drafts":[{"name":"...","description":"...","tags":"...","content":"...","example":"...","evidence":"..."}],
                 "tool_suggestions":[{"tool":"...","issue":"...","suggestion":"..."}]}

                工具调用统计：
                %s

                已有规则清单（active 状态，语义重复的处置禁止再沉淀）：
                %s

                对话内容：
                %s
                """.formatted(activeUsers, questionCount, MAX_PROBLEM_CARDS, MAX_MEMORY_RULES,
                    MAX_FAQ, MAX_TOOL_SUGGESTIONS, toolStatsText, activeRulesText, dialog);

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

    /** 拼 active 规则清单文本（标题 + 内容要点截断），注入自省 prompt 做 LLM 侧语义比对去重 */
    private String buildActiveRulesText() {
        List<AgentMemory> rules = agentMemoryService.listByStatus(AgentMemory.STATUS_ACTIVE);
        if (rules.isEmpty()) {
            return "（暂无）";
        }
        StringBuilder text = new StringBuilder();
        for (AgentMemory rule : rules) {
            text.append("- ").append(rule.getTitle())
                .append("：").append(abbreviate(rule.getContent(), 80)).append('\n');
        }
        return text.toString();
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
        appendUserCards(text, report.getUserCardsJson());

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

    /** 飞书报告追加用户明细段：谁提问、哪次交互体验最差（questions 明细太长不在飞书展开，看报告接口） */
    private void appendUserCards(StringBuilder text, String userCardsJson) {
        JsonNode cards = parseJsonArray(userCardsJson);
        if (!cards.isArray() || cards.isEmpty()) {
            return;
        }
        text.append("用户明细：\n");
        for (int i = 0; i < cards.size(); i++) {
            JsonNode card = cards.get(i);
            int totalCalls = 0;
            int totalFailed = 0;
            int totalGuards = 0;
            for (JsonNode question : card.path("questions")) {
                totalCalls += question.path("tool_calls").asInt(0);
                totalFailed += question.path("failed_calls").asInt(0);
                totalGuards += question.path("guard_events").asInt(0);
            }
            text.append(i + 1).append(". ").append(card.path("user_name").asText("未知用户"))
                .append("：提问 ").append(card.path("question_count").asInt(0))
                .append(" 次，工具调用 ").append(totalCalls)
                .append(" 次（失败 ").append(totalFailed)
                .append("），纠偏拦截 ").append(totalGuards).append(" 次\n");
            JsonNode worst = card.path("worst_case");
            if (!worst.isMissingNode() && !worst.isNull()) {
                text.append("   最差体验：").append(worst.path("text").asText())
                    .append("（失败 ").append(worst.path("failed_calls").asInt(0))
                    .append(" 次，拦截 ").append(worst.path("guard_events").asInt(0)).append(" 次）\n");
            }
        }
    }

    /** 把对话列表拼成文本（带 [用户名] 标记便于问题卡片归属，只保留 user/assistant 的文字，超长截断） */
    private String buildDialogText(List<ChatHistory> chats, Map<Integer, String> userNames) {
        StringBuilder dialog = new StringBuilder();
        for (ChatHistory chat : chats) {
            if (chat.getContent() == null || chat.getContent().getText() == null) {
                continue;
            }
            String role = "assistant".equals(chat.getRole()) ? "助手" : "用户";
            String name = userNames.getOrDefault(chat.getUserId(), "未知用户");
            dialog.append("[").append(name).append("] ").append(role).append(": ")
                .append(chat.getContent().getText()).append("\n");
            if (dialog.length() >= MAX_DIALOG_CHARS) {
                return dialog.substring(0, MAX_DIALOG_CHARS);
            }
        }
        return dialog.toString();
    }

    // ==================== 用户明细卡（确定性聚合） ====================

    /** 收集对话涉及的用户名映射（userId → username，查不到的跳过由展示侧兜底"未知用户"） */
    private Map<Integer, String> buildUserNameMap(List<ChatHistory> chats) {
        Map<Integer, String> userNames = new LinkedHashMap<>();
        for (ChatHistory chat : chats) {
            Integer userId = chat.getUserId();
            if (userId == null || userNames.containsKey(userId)) {
                continue;
            }
            BackendUser user = backendUserMapper.selectById(userId);
            if (user != null && user.getUsername() != null) {
                userNames.put(userId, user.getUsername());
            }
        }
        return userNames;
    }

    /**
     * 构建「用户 → 问题」明细卡（确定性聚合，不经 LLM）。
     *
     * <p>归属规则：会话内相邻两个用户提问之间的工具调用/纠偏拦截事件，按发生时间归属到前一个提问；
     * 首个提问之前的调用归属到首个提问。数据源：chat_history（问题原文与边界）、
     * ai_td_mcp_tool_log（调用/失败）、ai_td_agent_session_event（fabrication_guard 纠偏拦截）。</p>
     */
    private List<Map<String, Object>> buildUserCards(List<ChatHistory> chats) {
        // ① 会话内消息按时间排序，抽出各会话的用户提问
        Map<String, List<ChatHistory>> sessionMessages = new LinkedHashMap<>();
        for (ChatHistory chat : chats) {
            if (chat.getSessionId() == null || chat.getUserId() == null) {
                continue;
            }
            sessionMessages.computeIfAbsent(chat.getSessionId(), key -> new ArrayList<>()).add(chat);
        }
        if (sessionMessages.isEmpty()) {
            return List.of();
        }
        List<String> sessionIds = new ArrayList<>(sessionMessages.keySet());
        for (List<ChatHistory> messages : sessionMessages.values()) {
            messages.sort(Comparator.comparing(ChatHistory::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder())));
        }

        // ② 轻量拉取工具调用与纠偏拦截事件，按会话分组
        Map<String, List<McpToolLog>> sessionToolCalls = groupToolCalls(mcpToolLogMapper.selectToolCallsBySessions(sessionIds));
        Map<String, List<AgentSessionEvent>> sessionGuards = groupGuardEvents(agentSessionEventMapper.selectGuardEventsBySessions(sessionIds));

        // ③ 逐会话把调用/拦截按时间区间归属到问题，再按用户聚合
        Map<Integer, List<ReflectionQuestionStat>> userQuestions = new LinkedHashMap<>();
        for (Map.Entry<String, List<ChatHistory>> entry : sessionMessages.entrySet()) {
            List<ReflectionQuestionStat> questions = extractQuestions(entry.getValue());
            if (questions.isEmpty()) {
                continue;
            }
            attributeToolCalls(questions, sessionToolCalls.get(entry.getKey()));
            attributeGuardEvents(questions, sessionGuards.get(entry.getKey()));
            userQuestions.computeIfAbsent(questions.get(0).getUserId(), key -> new ArrayList<>()).addAll(questions);
        }

        // ④ 组装用户卡：标签（含重复提问判定）、worst_case、单用户问题条数截断
        List<Map<String, Object>> cards = new ArrayList<>();
        for (Map.Entry<Integer, List<ReflectionQuestionStat>> entry : userQuestions.entrySet()) {
            cards.add(buildUserCard(entry.getKey(), entry.getValue()));
        }
        return cards;
    }

    /** 抽取会话内的用户提问（role=user 且有文字），文本截断后按时间升序 */
    private List<ReflectionQuestionStat> extractQuestions(List<ChatHistory> messages) {
        List<ReflectionQuestionStat> questions = new ArrayList<>();
        for (ChatHistory chat : messages) {
            if (!"user".equals(chat.getRole()) || chat.getContent() == null
                    || chat.getContent().getText() == null || chat.getContent().getText().isBlank()) {
                continue;
            }
            ReflectionQuestionStat stat = new ReflectionQuestionStat();
            stat.setUserId(chat.getUserId());
            stat.setTime(chat.getCreatedAt());
            stat.setText(abbreviate(chat.getContent().getText(), QUESTION_TEXT_MAX));
            questions.add(stat);
        }
        return questions;
    }

    /** 把会话内工具调用按时间区间归属到问题：失败计入 failed_calls，调用数累加 */
    private void attributeToolCalls(List<ReflectionQuestionStat> questions, List<McpToolLog> toolCalls) {
        if (toolCalls == null || toolCalls.isEmpty()) {
            return;
        }
        for (McpToolLog call : toolCalls) {
            ReflectionQuestionStat owner = findOwnerQuestion(questions, call.getCreatedAt());
            if (owner == null) {
                continue;
            }
            owner.setToolCalls(owner.getToolCalls() + 1);
            if ("error".equals(call.getStatus())) {
                owner.setFailedCalls(owner.getFailedCalls() + 1);
            }
        }
    }

    /** 把会话内纠偏拦截事件（fabrication_guard）按时间区间归属到问题 */
    private void attributeGuardEvents(List<ReflectionQuestionStat> questions, List<AgentSessionEvent> events) {
        if (events == null || events.isEmpty()) {
            return;
        }
        for (AgentSessionEvent event : events) {
            ReflectionQuestionStat owner = findOwnerQuestion(questions, event.getCreatedAt());
            if (owner != null) {
                owner.setGuardEvents(owner.getGuardEvents() + 1);
            }
        }
    }

    /**
     * 找时间点归属的问题：取 time &lt;= 事件时间的最后一个提问（区间 [q_i, q_{i+1})）；
     * 事件早于首个提问时归属首个提问；两列表均已按时间升序。
     */
    private ReflectionQuestionStat findOwnerQuestion(List<ReflectionQuestionStat> questions, LocalDateTime time) {
        if (time == null || questions.isEmpty()) {
            return null;
        }
        ReflectionQuestionStat owner = questions.get(0);
        for (ReflectionQuestionStat question : questions) {
            if (question.getTime() == null || !question.getTime().isAfter(time)) {
                owner = question;
            } else {
                break;
            }
        }
        return owner;
    }

    /** 组装单个用户卡：标签 + worst_case + 问题列表（超出上限取最近的） */
    private Map<String, Object> buildUserCard(Integer userId, List<ReflectionQuestionStat> questions) {
        // 重复提问判定：同一用户同文提问出现 >1 次
        Map<String, Integer> textCounts = new LinkedHashMap<>();
        for (ReflectionQuestionStat question : questions) {
            textCounts.merge(question.getText(), 1, Integer::sum);
        }
        for (ReflectionQuestionStat question : questions) {
            List<String> tags = new ArrayList<>();
            if (question.getFailedCalls() > 0) {
                tags.add("工具试错");
            }
            if (question.getGuardEvents() > 0) {
                tags.add("纠偏拦截");
            }
            if (textCounts.getOrDefault(question.getText(), 0) > 1) {
                tags.add("重复提问");
            }
            question.setTags(tags);
        }

        // worst_case：失败×2 + 拦截×3 + 重复×1 评分最高的问题（无负分问题时省略）
        ReflectionQuestionStat worst = null;
        int worstScore = 0;
        for (ReflectionQuestionStat question : questions) {
            int score = question.getFailedCalls() * 2 + question.getGuardEvents() * 3
                + (textCounts.getOrDefault(question.getText(), 0) > 1 ? 1 : 0);
            if (score > worstScore) {
                worstScore = score;
                worst = question;
            }
        }

        // 问题列表截断：保留最近的（列表按时间升序，从尾部取）
        List<ReflectionQuestionStat> shown = questions.size() <= MAX_QUESTIONS_PER_USER_CARD
            ? questions : questions.subList(questions.size() - MAX_QUESTIONS_PER_USER_CARD, questions.size());

        Map<String, Object> card = new LinkedHashMap<>();
        BackendUser user = backendUserMapper.selectById(userId);
        card.put("user_id", userId);
        card.put("user_name", user == null || user.getUsername() == null ? "未知用户" : user.getUsername());
        card.put("question_count", questions.size());
        card.put("questions", shown.stream().map(this::questionToMap).toList());
        if (worst != null) {
            card.put("worst_case", questionToMap(worst));
        }
        return card;
    }

    /** 问题统计转为落库 JSON 结构（text/tool_calls/failed_calls/guard_events/tags） */
    private Map<String, Object> questionToMap(ReflectionQuestionStat stat) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("text", stat.getText());
        map.put("tool_calls", stat.getToolCalls());
        map.put("failed_calls", stat.getFailedCalls());
        map.put("guard_events", stat.getGuardEvents());
        map.put("tags", stat.getTags());
        return map;
    }

    /** 工具调用轻量记录按会话分组（已按时间升序） */
    private Map<String, List<McpToolLog>> groupToolCalls(List<McpToolLog> toolCalls) {
        Map<String, List<McpToolLog>> grouped = new LinkedHashMap<>();
        for (McpToolLog call : toolCalls) {
            grouped.computeIfAbsent(call.getSessionId(), key -> new ArrayList<>()).add(call);
        }
        return grouped;
    }

    /** 纠偏拦截事件按会话分组（已按时间升序） */
    private Map<String, List<AgentSessionEvent>> groupGuardEvents(List<AgentSessionEvent> events) {
        Map<String, List<AgentSessionEvent>> grouped = new LinkedHashMap<>();
        for (AgentSessionEvent event : events) {
            grouped.computeIfAbsent(event.getSessionId(), key -> new ArrayList<>()).add(event);
        }
        return grouped;
    }

    /** 文本截断，超长补省略号 */
    private String abbreviate(String text, int maxLen) {
        String trimmed = text.trim();
        return trimmed.length() <= maxLen ? trimmed : trimmed.substring(0, maxLen) + "…";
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
