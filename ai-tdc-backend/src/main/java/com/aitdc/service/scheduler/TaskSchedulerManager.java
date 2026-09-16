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

import com.aitdc.mapper.BackendUserMapper;
import com.aitdc.mapper.ScheduledTaskMapper;
import com.aitdc.model.BackendUser;
import com.aitdc.model.ScheduledTask;
import com.aitdc.service.crawler.HtmlCrawlerService;
import com.aitdc.service.feishu.FeishuService;
import com.aitdc.service.sandbox.SandboxService;

/**
 * 定时任务调度管理器。
 *
 * <p>维护任务 ID 到 {@link ScheduledFuture} 的映射，负责把 enabled 的定时爬虫任务
 * 注册进 Spring 调度器、按需停用/刷新。每个任务触发时执行"抓取 → 保存入库或飞书推送"，
 * 并回写最近执行时间。</p>
 *
 * @author ai-tdc
 * @date 2026-09-04
 */
@Component
public class TaskSchedulerManager {

    private static final Logger log = LoggerFactory.getLogger(TaskSchedulerManager.class);

    private static final String STATUS_ENABLED = "enabled";
    /** 飞书推送抓取正文的最大长度（控制消息体量） */
    private static final int FEISHU_TEXT_LIMIT = 4000;

    private final ScheduledTaskMapper taskMapper;
    private final HtmlCrawlerService crawlerService;
    private final SandboxService sandboxService;
    private final FeishuService feishuService;
    private final BackendUserMapper backendUserMapper;

    private final ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
    private final ConcurrentHashMap<Long, ScheduledFuture<?>> futures = new ConcurrentHashMap<>();

    public TaskSchedulerManager(ScheduledTaskMapper taskMapper,
                                HtmlCrawlerService crawlerService,
                                SandboxService sandboxService,
                                FeishuService feishuService,
                                BackendUserMapper backendUserMapper) {
        this.taskMapper = taskMapper;
        this.crawlerService = crawlerService;
        this.sandboxService = sandboxService;
        this.feishuService = feishuService;
        this.backendUserMapper = backendUserMapper;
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

    /** 组装任务触发逻辑：抓取 URL，按任务配置保存入库或飞书推送，回写最近执行时间。 */
    private Runnable buildRunnable(ScheduledTask task) {
        return () -> executeTask(task);
    }

    /**
     * 立即执行一次任务（供手动触发与调度触发，不影响调度计划）。
     *
     * <p>抓取成功后按任务配置分流：</p>
     * <ul>
     *   <li>saveData=true：写入数据沙箱（指定数据集或按任务名自动建数据集），飞书提醒已保存</li>
     *   <li>saveData=false：不落库，把抓取正文截断后飞书发给任务归属人</li>
     * </ul>
     *
     * @return 执行是否成功（抓取或入库失败返回 false；飞书推送失败不影响结果）
     */
    public boolean executeTask(ScheduledTask task) {
        String text;
        try {
            text = crawlerService.fetchText(task.getTargetUrl());
        } catch (Exception e) {
            log.warn("scheduled task execute failed, id={}, name={}, error={}",
                task.getId(), task.getName(), e.getMessage());
            return false;
        }

        String datasetName = null;
        if (!Boolean.FALSE.equals(task.getSaveData())) {
            // 保存模式：优先写入指定数据集，否则按任务名自动建数据集
            Long datasetId = task.getTargetDatasetId() != null
                ? task.getTargetDatasetId()
                : sandboxService.ensureDataset("定时任务-" + task.getName(),
                    task.getTargetUrl(), "定时任务自动入库", task.getCreatedBy()).getId();
            sandboxService.appendRecords(datasetId, List.of(toRecordJson(text)));
            datasetName = String.valueOf(datasetId);
        }

        // 飞书提醒任务归属人；推送失败不阻断任务执行
        notifyOwner(task, text, datasetName);

        taskMapper.updateLastRunAt(task.getId(), java.time.LocalDateTime.now());
        log.info("scheduled task executed, id={}, name={}", task.getId(), task.getName());
        return true;
    }

    /** 把抓取正文包装成一条沙箱记录 JSON（手动转义保证合法）。 */
    private String toRecordJson(String text) {
        StringBuilder escaped = new StringBuilder(text.length() + 32);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"' || c == '\\') {
                escaped.append('\\');
            }
            escaped.append(c);
        }
        return "{\"crawled_at\": \"" + java.time.LocalDateTime.now()
            + "\", \"page_text\": \"" + escaped + "\"}";
    }

    /** 飞书通知任务归属人：保存模式提示已入库，否则直接发抓取正文。 */
    private void notifyOwner(ScheduledTask task, String text, String datasetName) {
        try {
            String email = resolveOwnerEmail(task);
            if (email == null) {
                log.warn("scheduled task owner email not found, skip feishu notify, id={}", task.getId());
                return;
            }
            if (datasetName != null) {
                feishuService.sendTextMessage("email", email,
                    "【定时任务】" + task.getName() + " 执行完成，抓取数据已保存到数据沙箱（数据集ID=" + datasetName + "）。");
            } else {
                String body = text.length() > FEISHU_TEXT_LIMIT
                    ? text.substring(0, FEISHU_TEXT_LIMIT) + "\n...[内容过长已截断]"
                    : text;
                feishuService.sendTextMessage("email", email,
                    "【定时任务】" + task.getName() + " 执行完成，本次未保存入库，抓取内容如下：\n\n" + body);
            }
        } catch (Exception e) {
            log.warn("scheduled task feishu notify failed, id={}, error={}", task.getId(), e.getMessage());
        }
    }

    /** 解析任务归属人邮箱（backend_user.username 即登录邮箱）；无法解析返回 null。 */
    private String resolveOwnerEmail(ScheduledTask task) {
        if (task.getUserId() == null) {
            return null;
        }
        BackendUser user = backendUserMapper.selectById(task.getUserId());
        return user == null ? null : user.getUsername();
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