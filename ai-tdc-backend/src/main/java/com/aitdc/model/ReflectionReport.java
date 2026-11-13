package com.aitdc.model;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 每日自省报告实体，对应 ai_td_reflection_report 表。
 *
 * <p>每日凌晨自省任务汇总全站问答后生成：
 * 活跃用户数、提问数、高频问题（FAQ）、Skill 草稿、工具优化建议。</p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
public class ReflectionReport {

    private Long id;
    /** 报告归属日期（统计的是前一天的数据） */
    private LocalDate reportDate;
    /** 活跃用户数 */
    private Integer activeUsers;
    /** 用户提问总数（role=user 消息数） */
    private Integer questionCount;
    /** 高频问题 JSON 数组：[{"question","count","summary"}] */
    private String faqJson;
    /** 本次生成的 Skill 草稿 JSON 数组：[{"skill_id","name","reason"}] */
    private String skillDraftsJson;
    /** 工具描述优化建议 JSON 数组：[{"tool","issue","suggestion"}] */
    private String toolSuggestionsJson;
    /** 昨日工具调用统计 JSON 数组：[{"tool","calls","failed","failure_rate","avg_ms"}] */
    private String toolStatsJson;
    /** 问题卡片 JSON 数组：[{"title","symptom","root_cause","action","destination","users"}] */
    private String problemCardsJson;
    /** 用户明细 JSON 数组：[{"user_id","user_name","question_count","questions":[{"text","tool_calls","failed_calls","guard_events","tags"}],"worst_case"}] */
    private String userCardsJson;
    /** 飞书报告是否已推送：0未推送/1已推送 */
    private Integer feishuSent;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public LocalDate getReportDate() {
        return reportDate;
    }

    public void setReportDate(LocalDate reportDate) {
        this.reportDate = reportDate;
    }

    public Integer getActiveUsers() {
        return activeUsers;
    }

    public void setActiveUsers(Integer activeUsers) {
        this.activeUsers = activeUsers;
    }

    public Integer getQuestionCount() {
        return questionCount;
    }

    public void setQuestionCount(Integer questionCount) {
        this.questionCount = questionCount;
    }

    public String getFaqJson() {
        return faqJson;
    }

    public void setFaqJson(String faqJson) {
        this.faqJson = faqJson;
    }

    public String getSkillDraftsJson() {
        return skillDraftsJson;
    }

    public void setSkillDraftsJson(String skillDraftsJson) {
        this.skillDraftsJson = skillDraftsJson;
    }

    public String getToolSuggestionsJson() {
        return toolSuggestionsJson;
    }

    public void setToolSuggestionsJson(String toolSuggestionsJson) {
        this.toolSuggestionsJson = toolSuggestionsJson;
    }

    public String getToolStatsJson() {
        return toolStatsJson;
    }

    public void setToolStatsJson(String toolStatsJson) {
        this.toolStatsJson = toolStatsJson;
    }

    public String getProblemCardsJson() {
        return problemCardsJson;
    }

    public void setProblemCardsJson(String problemCardsJson) {
        this.problemCardsJson = problemCardsJson;
    }

    public String getUserCardsJson() {
        return userCardsJson;
    }

    public void setUserCardsJson(String userCardsJson) {
        this.userCardsJson = userCardsJson;
    }

    public Integer getFeishuSent() {
        return feishuSent;
    }

    public void setFeishuSent(Integer feishuSent) {
        this.feishuSent = feishuSent;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    @Override
    public String toString() {
        return "ReflectionReport{"
            + "id=" + id
            + ", reportDate=" + reportDate
            + ", activeUsers=" + activeUsers
            + ", questionCount=" + questionCount
            + ", feishuSent=" + feishuSent
            + '}';
    }
}
