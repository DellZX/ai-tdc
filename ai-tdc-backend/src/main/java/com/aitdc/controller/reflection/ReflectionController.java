package com.aitdc.controller.reflection;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.model.ReflectionReport;
import com.aitdc.model.Skill;
import com.aitdc.service.SkillService;
import com.aitdc.service.reflection.DailyReflectionService;
import com.aitdc.service.reflection.ToolCoverageWeeklyJob;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;

/**
 * 每日自省管理接口：自省报告查看、Skill 草稿审核（发布/驳回）、手动触发自省与覆盖率校验。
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

    public ReflectionController(DailyReflectionService dailyReflectionService,
                                SkillService skillService,
                                ToolCoverageWeeklyJob toolCoverageWeeklyJob) {
        this.dailyReflectionService = dailyReflectionService;
        this.skillService = skillService;
        this.toolCoverageWeeklyJob = toolCoverageWeeklyJob;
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

    /** 手动触发自省（回看最近 3 天对话） */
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
        item.put("feishu_sent", Integer.valueOf(1).equals(report.getFeishuSent()));
        item.put("created_at", report.getCreatedAt());
        return item;
    }

    private Map<String, Object> success(Object data) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("code", 0);
        resp.put("data", data);
        return resp;
    }
}
