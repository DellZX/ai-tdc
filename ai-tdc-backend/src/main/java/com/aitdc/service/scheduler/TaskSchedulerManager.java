package com.aitdc.service.scheduler;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;

import jakarta.annotation.PostConstruct;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Component;

import com.aitdc.mapper.ScheduledTaskMapper;
import com.aitdc.model.ScheduledTask;
import com.aitdc.service.crawler.HtmlCrawlerService;
import com.aitdc.service.sandbox.SandboxService;

/**
 * 定时任务调度管理器。
 *
 * <p>维护任务 ID 到 {@link ScheduledFuture} 的映射，负责把 enabled 的定时爬虫任务
 * 注册进 Spring 调度器、按需停用/刷新。每个任务触发时执行"抓取 → 可选入库沙箱"，
 * 并回写最近执行时间。</p>
 *
 * @author ai-tdc
 * @date 2026-09-04
 */
@Component
public class TaskSchedulerManager {

    private static final Logger log = LoggerFactory.getLogger(TaskSchedulerManager.class);

    private static final String STATUS_ENABLED = "enabled";
    private static final String TASK_TYPE_CRAWL_SAVE = "crawl_save";

    private final ScheduledTaskMapper taskMapper;
    private final HtmlCrawlerService crawlerService;
    private final SandboxService sandboxService;

    private final ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
    private final ConcurrentHashMap<Long, ScheduledFuture<?>> futures = new ConcurrentHashMap<>();

    public TaskSchedulerManager(ScheduledTaskMapper taskMapper,
                                HtmlCrawlerService crawlerService,
                                SandboxService sandboxService) {
        this.taskMapper = taskMapper;
        this.crawlerService = crawlerService;
        this.sandboxService = sandboxService;
    }

    /**
     * 应用启动后扫描 enabled 任务并注册；同时供外部在任务变更后刷新。
     */
    @PostConstruct
    public void init() {
        scheduler.setPoolSize(4);
        scheduler.setThreadNamePrefix("ai-tdc-task-");
        scheduler.initialize();
        reloadEnabled();
    }

    /**
     * 重新加载全部 enabled 任务（取消存量后重建）。
     */
    public void reloadEnabled() {
        List<ScheduledTask> enabled = taskMapper.selectByStatus(STATUS_ENABLED);
        futures.keySet().forEach(this::cancelTask);
        enabled.forEach(this::registerTask);
        log.info("scheduled tasks reloaded, count={}", enabled.size());
    }

    /**
     * 注册单个任务；若该任务已注册则先取消再重建。
     */
    public void registerTask(ScheduledTask task) {
        cancelTask(task.getId());
        if (!STATUS_ENABLED.equals(task.getStatus()) || task.getCron() == null) {
            return;
        }
        try {
            ScheduledFuture<?> future =
                scheduler.schedule(buildRunnable(task), new CronTrigger(normalizeCron(task.getCron())));
            futures.put(task.getId(), future);
            log.info("scheduled task registered, id={}, name={}, cron={}", task.getId(), task.getName(), task.getCron());
        } catch (IllegalArgumentException e) {
            log.warn("scheduled task cron invalid, id={}, cron={}, error={}",
                task.getId(), task.getCron(), e.getMessage());
        }
    }

    /**
     * 取消并移除指定任务。
     */
    public void cancelTask(Long taskId) {
        ScheduledFuture<?> future = futures.remove(taskId);
        if (future != null) {
            future.cancel(false);
        }
    }

    /** 组装任务触发逻辑：抓取 URL，crawl_save 类型追加入库沙箱，回写最近执行时间。 */
    private Runnable buildRunnable(ScheduledTask task) {
        return () -> {
            try {
                String text = crawlerService.fetchText(task.getTargetUrl());
                if (TASK_TYPE_CRAWL_SAVE.equals(task.getTaskType())
                        && task.getTargetDatasetId() != null) {
                    // 入库时把抓取的正文作为一条记录存入目标数据集（JSON 转义保证合法）
                    StringBuilder escaped = new StringBuilder(text.length() + 32);
                    for (int i = 0; i < text.length(); i++) {
                        char c = text.charAt(i);
                        if (c == '"' || c == '\\') {
                            escaped.append('\\');
                        }
                        escaped.append(c);
                    }
                    sandboxService.appendRecords(task.getTargetDatasetId(),
                        List.of("{\"crawled_at\": \""
                            + java.time.LocalDateTime.now() + "\", \"page_text\": \"" + escaped + "\"}"));
                }
                taskMapper.updateLastRunAt(task.getId(), java.time.LocalDateTime.now());
                log.info("scheduled task executed, id={}, name={}", task.getId(), task.getName());
            } catch (Exception e) {
                log.warn("scheduled task execute failed, id={}, name={}, error={}",
                    task.getId(), task.getName(), e.getMessage());
            }
        };
    }

    /**
     * Spring CronTrigger 使用 6 段（含秒）cron；若用户只传 5 段则自动补齐秒位为 0。
     */
    private String normalizeCron(String cron) {
        String trimmed = cron.trim();
        int parts = trimmed.split("\\s+").length;
        return parts <= 5 ? "0 " + trimmed : trimmed;
    }
}