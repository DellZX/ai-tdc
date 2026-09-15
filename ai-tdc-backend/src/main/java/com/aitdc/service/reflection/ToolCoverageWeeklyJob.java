package com.aitdc.service.reflection;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationContext;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Component;

import com.aitdc.runtime.chat.ChatToolRegistry;
import com.aitdc.service.feishu.FeishuService;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

/**
 * 接口覆盖率周校验任务：每周日凌晨 5 点比对 tool 包声明与运行时注册。
 *
 * <p>校验逻辑（全自动，无需手工维护映射表）：
 * <ol>
 *   <li>扫描 Spring 容器中 com.aitdc.mcp.tool 包下的全部工具 bean；</li>
 *   <li>反射收集这些 bean 上所有 @Tool 注解方法名（即"声明的工具"）；</li>
 *   <li>与 ChatToolRegistry 实际注册的工具名做差集，抓出
 *       "新增工具类忘记注册 / 工具方法被改名删除"两类回归；</li>
 *   <li>结果推送飞书周报（未配置飞书时只记日志）。</li>
 * </ol>
 *
 * <p>限制说明：controller 与工具的业务映射关系仍需人工评审，
 * 本任务保证的是"已声明的工具一定全部可被 AI 调用"。</p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Component
public class ToolCoverageWeeklyJob {

    private static final Logger log = LoggerFactory.getLogger(ToolCoverageWeeklyJob.class);

    /** 每周日凌晨 5 点执行（Spring 6 段 cron：秒 分 时 日 月 周） */
    private static final String WEEKLY_CRON = "0 0 5 * * SUN";

    /** 工具 bean 所在包（该包下所有 @Component 即工具类） */
    private static final String TOOL_PACKAGE = "com.aitdc.mcp.tool";

    private final ApplicationContext applicationContext;
    private final ChatToolRegistry chatToolRegistry;
    private final FeishuService feishuService;
    private final ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();

    /** 配置开关：ai.tdc.reflection.coverage-check-enabled，默认开启 */
    @Value("${ai.tdc.reflection.coverage-check-enabled:true}")
    private boolean coverageCheckEnabled;

    /** 配置开关：ai.tdc.reflection.coverage-notify-only-on-issue，默认开启——全覆盖时静默，仅发现缺失才推飞书 */
    @Value("${ai.tdc.reflection.coverage-notify-only-on-issue:true}")
    private boolean notifyOnlyOnIssue;

    public ToolCoverageWeeklyJob(ApplicationContext applicationContext,
                                 ChatToolRegistry chatToolRegistry,
                                 FeishuService feishuService) {
        this.applicationContext = applicationContext;
        this.chatToolRegistry = chatToolRegistry;
        this.feishuService = feishuService;
    }

    @PostConstruct
    public void init() {
        if (!coverageCheckEnabled) {
            log.info("tool coverage weekly check disabled by config");
            return;
        }
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("ai-tdc-coverage-");
        scheduler.initialize();
        scheduler.schedule(this::runSafely, new CronTrigger(WEEKLY_CRON));
        log.info("tool coverage weekly job registered, cron={}", WEEKLY_CRON);
    }

    @PreDestroy
    public void shutdown() {
        scheduler.shutdown();
    }

    /** 任务入口：异常兜底，避免调度线程中断 */
    public void runSafely() {
        try {
            String result = check();
            log.info("tool coverage weekly check finished: {}", result);
        } catch (Exception e) {
            log.error("tool coverage weekly check failed", e);
        }
    }

    /** 执行覆盖率比对并推送周报 */
    public String check() {
        // 1. 收集 tool 包内全部 bean 声明的 @Tool 方法名（按类统计）
        Map<String, Integer> declaredByClass = new TreeMap<>();
        Set<String> declaredNames = new TreeSet<>();
        for (Object bean : applicationContext.getBeansWithAnnotation(org.springframework.stereotype.Component.class).values()) {
            Class<?> targetClass = AopUtils.getTargetClass(bean);
            if (!targetClass.getPackageName().equals(TOOL_PACKAGE)) {
                continue;
            }
            int count = 0;
            for (Method method : targetClass.getMethods()) {
                if (method.isAnnotationPresent(org.springframework.ai.tool.annotation.Tool.class)) {
                    declaredNames.add(method.getName());
                    count++;
                }
            }
            if (count > 0) {
                declaredByClass.put(targetClass.getSimpleName(), count);
            }
        }

        // 2. 与运行时注册的工具名做差集
        Set<String> registeredNames = chatToolRegistry.listRegisteredToolNames();
        Set<String> missing = new TreeSet<>(declaredNames);
        missing.removeAll(registeredNames);

        // 3. 组装结果并推送飞书周报
        StringBuilder report = new StringBuilder();
        report.append("【AI-TDC 工具覆盖率周报】\n");
        report.append("声明工具 ").append(declaredNames.size())
            .append(" 个，已注册 ").append(registeredNames.size()).append(" 个\n");
        for (Map.Entry<String, Integer> entry : declaredByClass.entrySet()) {
            report.append("- ").append(entry.getKey()).append("：").append(entry.getValue()).append(" 个\n");
        }

        if (missing.isEmpty()) {
            report.append("校验结果：全部工具已注册，无遗漏 ✅");
        } else {
            report.append("校验结果：以下工具已声明但未注册，AI 无法调用 ❌\n");
            for (String name : missing) {
                report.append("- ").append(name).append("\n");
            }
        }

        // 全覆盖时静默（结果只记日志），仅发现缺失才打扰飞书；配置关闭则始终推送
        if (missing.isEmpty() && notifyOnlyOnIssue) {
            return "全覆盖（静默，未推飞书）：" + declaredNames.size() + " 个工具全部注册";
        }

        try {
            feishuService.sendNotification(report.toString());
        } catch (Exception e) {
            // 未配置飞书不阻断校验
            log.warn("coverage feishu report not sent: {}", e.getMessage());
        }
        return missing.isEmpty()
            ? "全覆盖：" + declaredNames.size() + " 个工具全部注册"
            : "缺失 " + missing.size() + " 个：" + String.join(", ", missing);
    }
}
