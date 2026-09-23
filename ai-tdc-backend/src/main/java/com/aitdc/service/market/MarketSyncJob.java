package com.aitdc.service.market;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

/**
 * 市场技能周度同步任务：每周一凌晨 5:00 从 GitHub 白名单仓库拉取热门技能，过安检后入 Skill 广场。
 *
 * <p>排在周度升级任务（4:30）之后错峰执行；独立单线程池，失败只记日志不影响主服务。</p>
 *
 * @author ai-tdc
 * @date 2026-09-23
 */
@Component
public class MarketSyncJob {

    private static final Logger log = LoggerFactory.getLogger(MarketSyncJob.class);

    /** 每周一凌晨 5:00 执行（Spring 6 段 cron：秒 分 时 日 月 周） */
    private static final String WEEKLY_CRON = "0 0 5 * * MON";

    private final MarketSkillSyncService marketSkillSyncService;
    private final ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();

    /** 配置开关：ai.tdc.market.sync-enabled，默认开启 */
    @Value("${ai.tdc.market.sync-enabled:true}")
    private boolean syncEnabled;

    public MarketSyncJob(MarketSkillSyncService marketSkillSyncService) {
        this.marketSkillSyncService = marketSkillSyncService;
    }

    @PostConstruct
    public void init() {
        if (!syncEnabled) {
            log.info("market sync disabled by config");
            return;
        }
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("ai-tdc-market-sync-");
        scheduler.initialize();
        scheduler.schedule(this::runSafely, new CronTrigger(WEEKLY_CRON));
        log.info("market sync job registered, cron={}", WEEKLY_CRON);
    }

    @PreDestroy
    public void shutdown() {
        scheduler.shutdown();
    }

    /** 任务入口：异常兜底，避免调度线程中断 */
    public void runSafely() {
        try {
            String result = marketSkillSyncService.runMarketSync();
            log.info("market sync job finished, result={}", result);
        } catch (Exception e) {
            log.error("market sync job failed", e);
        }
    }
}
