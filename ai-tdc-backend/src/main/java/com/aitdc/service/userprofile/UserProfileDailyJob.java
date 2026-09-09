package com.aitdc.service.userprofile;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

/**
 * 每日画像沉淀任务：凌晨 2 点把用户昨日对话交给 LLM 提炼画像。
 *
 * <p>仿 {@code TaskSchedulerManager} 的 ThreadPoolTaskScheduler + CronTrigger 模式，
 * 独立单线程池，失败只记日志不影响主服务。</p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Component
public class UserProfileDailyJob {

    private static final Logger log = LoggerFactory.getLogger(UserProfileDailyJob.class);

    /** 每天凌晨 2 点执行（Spring 6 段 cron：秒 分 时 日 月 周） */
    private static final String DAILY_CRON = "0 0 2 * * *";

    private final UserProfileService userProfileService;
    private final ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();

    /** 配置开关：ai.tdc.user-profile.daily-extract-enabled，默认开启 */
    @Value("${ai.tdc.user-profile.daily-extract-enabled:true}")
    private boolean dailyExtractEnabled;

    public UserProfileDailyJob(UserProfileService userProfileService) {
        this.userProfileService = userProfileService;
    }

    @PostConstruct
    public void init() {
        if (!dailyExtractEnabled) {
            log.info("user profile daily extraction disabled by config");
            return;
        }
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("ai-tdc-profile-");
        scheduler.initialize();
        scheduler.schedule(this::runSafely, new CronTrigger(DAILY_CRON));
        log.info("user profile daily job registered, cron={}", DAILY_CRON);
    }

    @PreDestroy
    public void shutdown() {
        scheduler.shutdown();
    }

    /** 任务入口：异常兜底，避免调度线程中断 */
    public void runSafely() {
        try {
            String result = userProfileService.runDailyExtraction();
            log.info("user profile daily job finished, result={}", result);
        } catch (Exception e) {
            log.error("user profile daily job failed", e);
        }
    }
}
