package com.aitdc.model;

import java.time.LocalDateTime;

/**
 * Skill 安装记录实体，对应 ai_td_skill_install 表。
 *
 * <p>记录用户安装了哪些 Skill，用于"我的技能"列表与防重复安装。</p>
 *
 * @author ai-tdc
 * @date 2026-07-15
 */
public class SkillInstall {

    private Long id;
    private Long skillId;
    private Integer userId;
    private LocalDateTime installedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getSkillId() {
        return skillId;
    }

    public void setSkillId(Long skillId) {
        this.skillId = skillId;
    }

    public Integer getUserId() {
        return userId;
    }

    public void setUserId(Integer userId) {
        this.userId = userId;
    }

    public LocalDateTime getInstalledAt() {
        return installedAt;
    }

    public void setInstalledAt(LocalDateTime installedAt) {
        this.installedAt = installedAt;
    }

    @Override
    public String toString() {
        return "SkillInstall{"
            + "id=" + id
            + ", skillId=" + skillId
            + ", userId=" + userId
            + ", installedAt=" + installedAt
            + '}';
    }
}
