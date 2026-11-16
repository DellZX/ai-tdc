package com.aitdc.service.dashboard.push;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;

/**
 * 看板定时推送调度器：每分钟扫描启用中的任务，cron 到期即触发执行。
 *
 * <p>设计要点：</p>
 * <ul>
 *   <li>内存维护 configId → 下次触发时间（含 cron 文本指纹），cron 被编辑后自动重算；</li>
 *   <li>触发即异步（专用小线程池），截图+AI 点评耗时不会拖住扫描节拍；</li>
 *   <li>Redisson 分布式锁按 configId+触发时刻 加锁（锁不释放,10 分钟自动过期），
 *       未来多实例部署同任务只跑一次；</li>
 *   <li>服务重启后 nextFire 重新从"当前时间"推算：错过的时间点不补跑（推送是
 *       "当天定点看板"场景,补跑历史时点的意义有限,避免重启风暴）。</li>
 * </ul>
 *
 * @author ai-tdc
 * @date 2026-11-13
 */
@Component
public class DashboardPushScheduler {

    private static final Logger log = LoggerFactory.getLogger(DashboardPushScheduler.class);

    /** 推送执行线程池：单线程足够（截图串行化也保护低内存服务器）,队列限 10 防积压 */
    private final ThreadPoolExecutor pushPool;

    private final DashboardPushService pushService;
    private final DashboardPushExecutor pushExecutor;
    private final RedissonClient redissonClient;

    /** configId → 调度状态（下次触发时刻 + cron 指纹） */
    private final Map<Long, NextFire> nextFireMap = new ConcurrentHashMap<>();

    public DashboardPushScheduler(DashboardPushService pushService,
                                  DashboardPushExecutor pushExecutor,
                                  RedissonClient redissonClient) {
        this.pushService = pushService;
        this.pushExecutor = pushExecutor;
        this.redissonClient = redissonClient;
        this.pushPool = new ThreadPoolExecutor(1, 1, 60, TimeUnit.SECONDS,
                new java.util.concurrent.LinkedBlockingQueue<>(10),
                runnable -> {
                    Thread thread = new Thread(runnable, "dashboard-push-exec");
                    thread.setDaemon(true);
                    return thread;
                });
    }

    /** 每分钟扫描：到期即投递执行（fixedDelay 保证上一轮扫完再扫,不受执行耗时影响） */
    @Scheduled(fixedDelay = 60_000, initialDelay = 15_000)
    public void scanAndDispatch() {
        List<Map<String, Object>> enabledConfigs;
        try {
            enabledConfigs = pushService.listEnabledConfigs();
        } catch (Exception e) {
            log.error("[DashboardPush] 扫描推送配置失败", e);
            return;
        }
        Instant now = Instant.now();
        for (Map<String, Object> config : enabledConfigs) {
            try {
                dispatchIfDue(config, now);
            } catch (Exception e) {
                // 单个配置异常（如 cron 损坏）不影响其他任务
                log.warn("[DashboardPush] 处理推送配置异常: configId={}, cause={}",
                        config.get("id"), e.getMessage());
            }
        }
        // 清理已禁用/已删除任务的内存状态
        nextFireMap.keySet().removeIf(configId -> enabledConfigs.stream()
                .noneMatch(config -> String.valueOf(config.get("id")).equals(String.valueOf(configId))));
    }

    /** 判断某配置是否到期；到期则抢锁并投递线程池执行 */
    private void dispatchIfDue(Map<String, Object> config, Instant now) {
        Long configId = Long.valueOf(config.get("id").toString());
        String cronExpr = String.valueOf(config.get("cronExpr"));

        CronExpression cron;
        try {
            cron = CronExpression.parse(cronExpr);
        } catch (IllegalArgumentException e) {
            log.warn("[DashboardPush] 配置 cron 非法,跳过: configId={}, cron={}", configId, cronExpr);
            return;
        }
        NextFire state = nextFireMap.get(configId);
        if (state == null || !state.cronExpr.equals(cronExpr)) {
            // 新任务或 cron 被编辑:重新从当前时间推算下次触发
            nextFireMap.put(configId, new NextFire(cron.next(now), cronExpr));
            return;
        }
        if (now.isBefore(state.nextFireTime())) {
            return;
        }
        // 到期：抢分布式锁（configId+触发时刻,防多实例重复）→ 投递异步执行 → 推进 nextFire。
        // 锁固定租约 600 秒、不手动解锁:执行已移交执行器线程池,解锁必须在持有线程,
        // 让锁到期自动释放即可（单次推送远小于 10 分钟,泄漏风险为零）
        Instant fireTime = state.nextFireTime();
        String lockKey = "ai-tdc:push:lock:" + configId + ":" + fireTime.getEpochSecond();
        RLock lock = redissonClient.getLock(lockKey);
        boolean locked;
        try {
            locked = lock.tryLock(0, 600, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        if (!locked) {
            log.info("[DashboardPush] 其他实例已持有触发锁,跳过: configId={}, fire={}", configId, fireTime);
            nextFireMap.put(configId, new NextFire(cron.next(now), cronExpr));
            return;
        }
        try {
            nextFireMap.put(configId, new NextFire(cron.next(fireTime), cronExpr));
            // 复用执行器串行线程池:截图吃内存,所有推送全局串行保护低配服务器
            pushExecutor.submitPush(configId);
            log.info("[DashboardPush] 已触发推送: configId={}, task={}, fire={}",
                    configId, config.get("taskName"), fireTime);
        } catch (Exception e) {
            // 线程池拒绝/投递失败:推迟一分钟重试
            nextFireMap.put(configId, new NextFire(now.plusSeconds(60), cronExpr));
            log.error("[DashboardPush] 推送投递失败,推迟一分钟重试: configId={}", configId, e);
        }
    }

    /** 下次触发状态（cron 指纹用于检测任务被编辑） */
    private record NextFire(Instant nextFireTime, String cronExpr) {
    }
}
