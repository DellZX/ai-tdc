package com.aitdc.service.reflection;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

import com.aitdc.mapper.ChatHistoryMapper;
import com.aitdc.mapper.ReflectionReportMapper;
import com.aitdc.model.ChatHistory;
import com.aitdc.model.ReflectionReport;
import com.aitdc.model.Skill;
import com.aitdc.service.SkillService;
import com.aitdc.service.feishu.FeishuService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 每日自省服务：汇总全站问答 → LLM 提炼 FAQ / Skill 草稿 / 工具优化建议 → 落库 + 飞书报告。
 *
 * <p>设计参考大厂 Agent 的"经验沉淀"闭环：
 * <ol>
 *   <li><b>汇总</b>：统计昨日活跃用户数与提问量，拉取全站对话；</li>
 *   <li><b>提炼</b>：LLM 聚类高频问题、识别可复用工作流生成 Skill 草稿（draft 状态）；</li>
 *   <li><b>审核</b>：草稿经管理页人工发布（draft→published）后进入技能市场；</li>
 *   <li><b>回流</b>：技能被 @调用 时 use_count 累加，作为后续排序与自省的信号。</li>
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
    /** 单次最多生成的 Skill 草稿数 */
    private static final int MAX_SKILL_DRAFTS = 3;
    /** 单次最多保留的工具优化建议条数 */
    private static final int MAX_TOOL_SUGGESTIONS = 3;
    /** 自省读取的消息条数上限 */
    private static final int REFLECT_MESSAGE_LIMIT = 2000;
    /** 手动自省回看的天数 */
    private static final int MANUAL_REFLECT_DAYS = 3;
    /** AI 生成草稿的作者名 */
    private static final String DRAFT_AUTHOR = "AI 自省";

    private final ChatHistoryMapper chatHistoryMapper;
    private final ReflectionReportMapper reflectionReportMapper;
    private final SkillService skillService;
    private final ChatClient chatClient;
    private final FeishuService feishuService;
    private final ObjectMapper objectMapper;

    public DailyReflectionService(ChatHistoryMapper chatHistoryMapper,
                                  ReflectionReportMapper reflectionReportMapper,
                                  SkillService skillService,
                                  ChatClient chatClient,
                                  FeishuService feishuService) {
        this.chatHistoryMapper = chatHistoryMapper;
        this.reflectionReportMapper = reflectionReportMapper;
        this.skillService = skillService;
        this.chatClient = chatClient;
        this.feishuService = feishuService;
        this.objectMapper = new ObjectMapper();
    }

    /** 每日自省入口：汇总昨日的全站对话 */
    public String runDailyReflection() {
        LocalDate dataDate = LocalDate.now().minusDays(1);
        return reflect(dataDate, dataDate.atStartOfDay(), LocalDate.now().atStartOfDay());
    }

    /** 手动触发自省（管理接口）：回看最近 3 天 */
    public String runManualReflection() {
        LocalDate endDate = LocalDate.now().plusDays(1);
        LocalDate startDate = LocalDate.now().minusDays(MANUAL_REFLECT_DAYS);
        return reflect(LocalDate.now(), startDate.atStartOfDay(), endDate.atStartOfDay());
    }

    /** 最近 N 天自省报告（管理页展示） */
    public List<ReflectionReport> listRecentReports(int limit) {
        return reflectionReportMapper.selectRecent(limit);
    }

    // ==================== 自省主流程：统计 → 提炼 → 草稿 → 报告 → 推送 ====================

    private String reflect(LocalDate reportDate, LocalDateTime startTime, LocalDateTime endTime) {
        // 同一天已生成过报告则跳过（定时重跑/手动与定时重叠时幂等）
        if (reflectionReportMapper.selectByDate(reportDate) != null) {
            return reportDate + " 的自省报告已存在，跳过";
        }

        int activeUsers = chatHistoryMapper.selectActiveUserIds(startTime, endTime).size();
        int questionCount = chatHistoryMapper.countByRoleInRange(startTime, endTime, "user");
        if (questionCount == 0) {
            return reportDate + " 无用户提问，跳过自省";
        }

        List<ChatHistory> chats = chatHistoryMapper.selectByTimeRange(startTime, endTime, REFLECT_MESSAGE_LIMIT);
        JsonNode insight = callLlmInsight(activeUsers, questionCount, buildDialogText(chats));

        List<Map<String, Object>> drafts = createSkillDrafts(insight.path("skill_drafts"));
        String faqJson = insight.path("faqs").toString();
        String toolSuggestionsJson = insight.path("tool_suggestions").toString();

        ReflectionReport report = new ReflectionReport();
        report.setReportDate(reportDate);
        report.setActiveUsers(activeUsers);
        report.setQuestionCount(questionCount);
        report.setFaqJson(faqJson);
        report.setSkillDraftsJson(toJsonString(drafts));
        report.setToolSuggestionsJson(toolSuggestionsJson);
        reflectionReportMapper.insert(report);

        boolean feishuSent = sendFeishuReport(report, drafts);
        if (feishuSent) {
            reflectionReportMapper.markFeishuSent(report.getId());
        }

        String result = "自省完成：活跃用户 " + activeUsers + "，提问 " + questionCount
            + "，新增技能草稿 " + drafts.size() + "，飞书推送 " + (feishuSent ? "成功" : "未配置/失败");
        log.info("daily reflection done, date={}, {}", reportDate, result);
        return result;
    }

    /** 调用 LLM 从对话中提炼 FAQ / Skill 草稿 / 工具建议 */
    private JsonNode callLlmInsight(int activeUsers, int questionCount, String dialog) {
        String prompt = """
                你是 AI 助手系统的每日自省分析器。以下是系统昨日全部用户的对话汇总（活跃用户 %d 人，提问 %d 条）。
                请完成三件事：

                1. faqs：聚类出最高频的问题（最多 %d 条），给出问题表述、出现次数、标准答案要点
                2. skill_drafts：识别"值得沉淀为可复用技能"的工作流——判断标准：同类问题被多次提出，且回答涉及固定的多步骤流程（查数据→分析→出结论）。只提炼真正可复用的，最多 %d 个；没有就输出 []
                3. tool_suggestions：如果发现用户反复表达某个工具不好用/找不到/参数不懂，给出优化建议，最多 %d 条；没有就输出 []

                skill_drafts 的 content 字段是 SKILL.md 格式的 Markdown，包含：能力说明、执行步骤、使用示例，步骤要具体到调用哪些工具。
                name 用英文小写连字符（如 netease-weekly-report），tags 用逗号分隔的中文标签。

                只输出 JSON 对象，不要任何其他内容，格式：
                {"faqs":[{"question":"...","count":3,"summary":"..."}],
                 "skill_drafts":[{"name":"...","description":"...","tags":"...","content":"...","example":"..."}],
                 "tool_suggestions":[{"tool":"...","issue":"...","suggestion":"..."}]}

                对话内容：
                %s
                """.formatted(activeUsers, questionCount, MAX_FAQ, MAX_SKILL_DRAFTS,
                    MAX_TOOL_SUGGESTIONS, dialog);

        String response = chatClient.prompt().user(prompt).call().content();
        return parseJsonObject(response);
    }

    /** 把 LLM 输出的草稿列表落库（按名称查重，重名跳过） */
    private List<Map<String, Object>> createSkillDrafts(JsonNode drafts) {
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

            Skill draft = new Skill();
            draft.setName(name);
            draft.setDescription(description);
            draft.setAuthor(DRAFT_AUTHOR);
            draft.setTags(item.path("tags").asText(""));
            draft.setContent(item.path("content").asText(""));
            draft.setExample(item.path("example").asText(""));
            draft.setStatus(Skill.STATUS_DRAFT);
            skillService.createSkill(draft);

            Map<String, Object> record = new LinkedHashMap<>();
            record.put("skill_id", draft.getId());
            record.put("name", name);
            record.put("description", description);
            created.add(record);
        }
        return created;
    }

    /** 组装并推送飞书自省日报（未配置 notify-email 时记日志跳过） */
    private boolean sendFeishuReport(ReflectionReport report, List<Map<String, Object>> drafts) {
        StringBuilder text = new StringBuilder();
        text.append("【AI-TDC 每日自省报告】").append(report.getReportDate()).append("\n");
        text.append("活跃用户：").append(report.getActiveUsers())
            .append("，提问：").append(report.getQuestionCount()).append("\n");

        JsonNode faqArray = parseJsonArray(report.getFaqJson());
        if (faqArray.isArray() && faqArray.size() > 0) {
            text.append("高频问题：\n");
            for (int i = 0; i < faqArray.size(); i++) {
                JsonNode faq = faqArray.get(i);
                text.append(i + 1).append(". ").append(faq.path("question").asText())
                    .append("（").append(faq.path("count").asInt(1)).append("次）\n");
            }
        }

        if (!drafts.isEmpty()) {
            text.append("新增技能草稿 ").append(drafts.size()).append(" 个（待审核）：\n");
            for (Map<String, Object> draft : drafts) {
                text.append("- ").append(draft.get("name")).append("：").append(draft.get("description")).append("\n");
            }
        }

        try {
            feishuService.sendNotification(text.toString());
            return true;
        } catch (Exception e) {
            // 未配置飞书或推送失败不阻断自省主流程
            log.warn("reflection feishu report not sent: {}", e.getMessage());
            return false;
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
