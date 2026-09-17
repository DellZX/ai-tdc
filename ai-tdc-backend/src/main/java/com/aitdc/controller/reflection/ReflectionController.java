package com.aitdc.controller.reflection;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.dto.MemoryCreateParam;
import com.aitdc.dto.PageContextParam;
import com.aitdc.model.AgentMemory;
import com.aitdc.model.PageContext;
import com.aitdc.model.ReflectionReport;
import com.aitdc.model.Skill;
import com.aitdc.service.SkillService;
import com.aitdc.service.chat.PageContextService;
import com.aitdc.service.reflection.AgentMemoryService;
import com.aitdc.service.reflection.DailyReflectionService;
import com.aitdc.service.reflection.ToolCoverageWeeklyJob;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Pattern;

/**
 * 每日自省管理接口：自省报告查看、Skill 草稿审核（发布/驳回）、经验规则审核（采纳/废弃）、
 * 页面上下文管理、手动触发自省与覆盖率校验。
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@RestController
@Validated
@RequestMapping("/ai-tdc/reflection")
public class ReflectionController {

    private final DailyReflectionService dailyReflectionService;
    private final SkillService skillService;
    private final ToolCoverageWeeklyJob toolCoverageWeeklyJob;
    private final AgentMemoryService agentMemoryService;
    private final PageContextService pageContextService;

    public ReflectionController(DailyReflectionService dailyReflectionService,
                                SkillService skillService,
                                ToolCoverageWeeklyJob toolCoverageWeeklyJob,
                                AgentMemoryService agentMemoryService,
                                PageContextService pageContextService) {
        this.dailyReflectionService = dailyReflectionService;
        this.skillService = skillService;
        this.toolCoverageWeeklyJob = toolCoverageWeeklyJob;
        this.agentMemoryService = agentMemoryService;
        this.pageContextService = pageContextService;
    }

    /** 最近 N 天自省报告（默认 30 天） */
    @GetMapping("/reports")
    public Map<String, Object> reports(
            @Min(1) @Max(90) @RequestParam(name = "limit", defaultValue = "30") Integer limit) {
        List<ReflectionReport> reports = dailyReflectionService.listRecentReports(limit);
        List<Map<String, Object>> data = reports.stream().map(this::toReportDto).toList();
        return success(data);
    }

    /** 待审核的 Skill 草稿列表 */
    @GetMapping("/skill-drafts")
    public Map<String, Object> skillDrafts() {
        List<Skill> drafts = skillService.listDraftSkills();
        return success(drafts.stream().map(skillService::toSkillDto).toList());
    }

    /** 发布草稿（draft→published），发布后进入技能市场 */
    @PostMapping("/skill-drafts/{id}/publish")
    public Map<String, Object> publishDraft(@Positive @PathVariable Long id) {
        boolean published = skillService.publishDraft(id);
        Map<String, Object> resp = success(null);
        resp.put("message", published ? "发布成功" : "草稿不存在或状态已流转");
        return resp;
    }

    /** 驳回草稿（draft→rejected） */
    @PostMapping("/skill-drafts/{id}/reject")
    public Map<String, Object> rejectDraft(@Positive @PathVariable Long id) {
        boolean rejected = skillService.rejectDraft(id);
        Map<String, Object> resp = success(null);
        resp.put("message", rejected ? "已驳回" : "草稿不存在或状态已流转");
        return resp;
    }

    /** 经验规则列表（status 可选：draft/active/archived，缺省查 draft+active） */
    @GetMapping("/memory")
    public Map<String, Object> memoryList(
            @Pattern(regexp = "^$|^(draft|active|archived)$",
                     message = "status 只能是 draft / active / archived")
            @RequestParam(name = "status", required = false) String status) {
        List<AgentMemory> rules = (status == null || status.isBlank())
            ? agentMemoryService.listByStatusAll()
            : agentMemoryService.listByStatus(status);
        return success(rules.stream().map(this::toMemoryDto).toList());
    }

    /** 手动新增经验规则草稿 */
    @PostMapping("/memory")
    public Map<String, Object> createMemory(@RequestBody MemoryCreateParam param) {
        boolean created = agentMemoryService.createDraft(param.title(), param.content(), param.triggerDesc(), null);
        Map<String, Object> resp = success(null);
        resp.put("message", created ? "已创建草稿" : "规则标题已存在");
        return resp;
    }

    /** 采纳经验规则（draft→active），采纳后注入对话 system prompt */
    @PostMapping("/memory/{id}/adopt")
    public Map<String, Object> adoptMemory(@Positive @PathVariable Long id) {
        boolean adopted = agentMemoryService.adopt(id);
        Map<String, Object> resp = success(null);
        resp.put("message", adopted ? "已采纳，规则将注入对话提示词" : "规则不存在或状态已流转");
        return resp;
    }

    /** 废弃经验规则（→archived），废弃后不再注入 */
    @PostMapping("/memory/{id}/archive")
    public Map<String, Object> archiveMemory(@Positive @PathVariable Long id) {
        boolean archived = agentMemoryService.archive(id);
        Map<String, Object> resp = success(null);
        resp.put("message", archived ? "已废弃" : "规则不存在");
        return resp;
    }

    /** 删除经验规则草稿（仅草稿可删） */
    @DeleteMapping("/memory/{id}")
    public Map<String, Object> deleteMemory(@Positive @PathVariable Long id) {
        boolean deleted = agentMemoryService.deleteDraft(id);
        Map<String, Object> resp = success(null);
        resp.put("message", deleted ? "已删除" : "仅草稿可删除");
        return resp;
    }

    /** 页面上下文字典列表（悬浮球按路由注入页面说明） */
    @GetMapping("/page-contexts")
    public Map<String, Object> pageContexts() {
        List<PageContext> pages = pageContextService.listAll();
        return success(pages.stream().map(this::toPageContextDto).toList());
    }

    /** 新增页面上下文（路由唯一） */
    @PostMapping("/page-contexts")
    public Map<String, Object> createPageContext(@RequestBody PageContextParam param) {
        PageContext record = new PageContext();
        record.setPageRoute(param.pageRoute());
        record.setPageName(param.pageName());
        record.setPageDesc(param.pageDesc());
        record.setDataHint(param.dataHint());
        boolean created = pageContextService.create(record);
        Map<String, Object> resp = success(null);
        resp.put("message", created ? "已创建" : "路由已存在");
        return resp;
    }

    /** 更新页面上下文 */
    @PutMapping("/page-contexts/{id}")
    public Map<String, Object> updatePageContext(@Positive @PathVariable Long id,
                                                 @RequestBody PageContextParam param) {
        PageContext record = new PageContext();
        record.setId(id);
        record.setPageRoute(param.pageRoute());
        record.setPageName(param.pageName());
        record.setPageDesc(param.pageDesc());
        record.setDataHint(param.dataHint());
        boolean updated = pageContextService.update(record);
        Map<String, Object> resp = success(null);
        resp.put("message", updated ? "已更新" : "页面不存在");
        return resp;
    }

    /** 删除页面上下文（逻辑删除） */
    @DeleteMapping("/page-contexts/{id}")
    public Map<String, Object> deletePageContext(@Positive @PathVariable Long id) {
        boolean deleted = pageContextService.delete(id);
        Map<String, Object> resp = success(null);
        resp.put("message", deleted ? "已删除" : "页面不存在");
        return resp;
    }

    /** 手动触发自省（与定时同口径总结昨天，已生成则覆盖更新） */
    @PostMapping("/run")
    public Map<String, Object> run() {
        String message = dailyReflectionService.runManualReflection();
        Map<String, Object> resp = success(null);
        resp.put("message", message);
        return resp;
    }

    /** 手动触发工具覆盖率校验（比对 tool 包声明与运行时注册，结果推送飞书） */
    @PostMapping("/coverage-check")
    public Map<String, Object> coverageCheck() {
        String message = toolCoverageWeeklyJob.check();
        Map<String, Object> resp = success(null);
        resp.put("message", message);
        return resp;
    }

    /** 报告转 DTO：JSON 字段原文返回，由前端解析展示 */
    private Map<String, Object> toReportDto(ReflectionReport report) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", report.getId());
        item.put("report_date", report.getReportDate());
        item.put("active_users", report.getActiveUsers());
        item.put("question_count", report.getQuestionCount());
        item.put("faqs", report.getFaqJson());
        item.put("skill_drafts", report.getSkillDraftsJson());
        item.put("tool_suggestions", report.getToolSuggestionsJson());
        item.put("tool_stats", report.getToolStatsJson());
        item.put("problem_cards", report.getProblemCardsJson());
        item.put("feishu_sent", Integer.valueOf(1).equals(report.getFeishuSent()));
        item.put("created_at", report.getCreatedAt());
        return item;
    }

    /** 经验规则转 DTO */
    private Map<String, Object> toMemoryDto(AgentMemory memory) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", memory.getId());
        item.put("title", memory.getTitle());
        item.put("content", memory.getContent());
        item.put("trigger_desc", memory.getTriggerDesc());
        item.put("status", memory.getStatus());
        item.put("source_report_id", memory.getSourceReportId());
        item.put("created_at", memory.getCreatedAt());
        item.put("updated_at", memory.getUpdatedAt());
        return item;
    }

    /** 页面上下文转 DTO */
    private Map<String, Object> toPageContextDto(PageContext page) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", page.getId());
        item.put("page_route", page.getPageRoute());
        item.put("page_name", page.getPageName());
        item.put("page_desc", page.getPageDesc());
        item.put("data_hint", page.getDataHint());
        item.put("created_at", page.getCreatedAt());
        item.put("updated_at", page.getUpdatedAt());
        return item;
    }

    private Map<String, Object> success(Object data) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("code", 0);
        resp.put("data", data);
        return resp;
    }
}
