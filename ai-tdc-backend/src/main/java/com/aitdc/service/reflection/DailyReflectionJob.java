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
 * 每日自省任务：凌晨 3 点汇总全站昨日问答，提炼 FAQ 与 Skill 草稿并推送飞书日报。
 *
 * <p>与画像沉淀任务（凌晨 2 点）错峰执行；独立单线程池，失败只记日志不影响主服务。</p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Component
public class DailyReflectionJob {

    private static final Logger log = LoggerFactory.getLogger(DailyReflectionJob.class);

    /** 每天凌晨 3 点执行（Spring 6 段 cron：秒 分 时 日 月 周） */
    private static final String DAILY_CRON = "0 0 3 * * *";

    private final DailyReflectionService dailyReflectionService;
    private final ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();

    /** 配置开关：ai.tdc.reflection.daily-enabled，默认开启 */
    @Value("${ai.tdc.reflection.daily-enabled:true}")
    private boolean dailyEnabled;

    public DailyReflectionJob(DailyReflectionService dailyReflectionService) {
        this.dailyReflectionService = dailyReflectionService;
    }

    @PostConstruct
    public void init() {
        if (!dailyEnabled) {
            log.info("daily reflection disabled by config");
            return;
        }
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("ai-tdc-reflect-");
        scheduler.initialize();
        scheduler.schedule(this::runSafely, new CronTrigger(DAILY_CRON));
        log.info("daily reflection job registered, cron={}", DAILY_CRON);
    }

    @PreDestroy
    public void shutdown() {
        scheduler.shutdown();
    }

    /** 任务入口：异常兜底，避免调度线程中断 */
    public void runSafely() {
        try {
            String result = dailyReflectionService.runDailyReflection();
            log.info("daily reflection job finished, result={}", result);
        } catch (Exception e) {
            log.error("daily reflection job failed", e);
        }
    }
}
