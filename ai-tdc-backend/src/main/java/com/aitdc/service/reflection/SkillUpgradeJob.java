package com.aitdc.service.reflection;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

/**
 * 周度 Skill 升级任务：每周一凌晨 4:30 把本周沉淀的同主题经验规则聚合升值为完整 Skill 草稿。
 *
 * <p>排在每日自省（3 点）之后执行，确保上周日的自省产物已入库可被聚类；
 * 独立单线程池，失败只记日志不影响主服务。</p>
 *
 * @author ai-tdc
 * @date 2026-09-23
 */
@Component
public class SkillUpgradeJob {

    private static final Logger log = LoggerFactory.getLogger(SkillUpgradeJob.class);

    /** 每周一凌晨 4:30 执行（Spring 6 段 cron：秒 分 时 日 月 周） */
    private static final String WEEKLY_CRON = "0 30 4 * * MON";

    private final SkillUpgradeService skillUpgradeService;
    private final ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();

    /** 配置开关：ai.tdc.skill-upgrade.enabled，默认开启 */
    @Value("${ai.tdc.skill-upgrade.enabled:true}")
    private boolean upgradeEnabled;

    public SkillUpgradeJob(SkillUpgradeService skillUpgradeService) {
        this.skillUpgradeService = skillUpgradeService;
    }

    @PostConstruct
    public void init() {
        if (!upgradeEnabled) {
            log.info("weekly skill upgrade disabled by config");
            return;
        }
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("ai-tdc-skill-upgrade-");
        scheduler.initialize();
        scheduler.schedule(this::runSafely, new CronTrigger(WEEKLY_CRON));
        log.info("weekly skill upgrade job registered, cron={}", WEEKLY_CRON);
    }

    @PreDestroy
    public void shutdown() {
        scheduler.shutdown();
    }

    /** 任务入口：异常兜底，避免调度线程中断 */
    public void runSafely() {
        try {
            String result = skillUpgradeService.runWeeklyUpgrade();
            log.info("weekly skill upgrade job finished, result={}", result);
        } catch (Exception e) {
            log.error("weekly skill upgrade job failed", e);
        }
    }
}
