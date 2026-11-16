package com.aitdc.service.dashboard.push;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.aitdc.model.DashboardWidget;
import com.aitdc.service.dashboard.DashboardService;
import com.aitdc.service.dashboard.DashboardWidgetDataService;
import com.aitdc.dto.WidgetDataRequest;
import com.aitdc.service.feishu.FeishuService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * 看板定时推送执行器（四段分层：①组装 → ②取数 → ③组装卡片 → ④推送落库）。
 *
 * <p>降级策略（任一环节失败不阻断后续环节，业务侧只关心结果卡片）：</p>
 * <ul>
 *   <li>截图失败 → 降级纯数据卡片（数据摘要仍可见）</li>
 *   <li>单卡片取数失败 → 该卡片跳过，不进点评摘要</li>
 *   <li>AI 点评失败 → 卡片不带点评</li>
 * </ul>
 *
 * <p>执行线程池：单线程串行（截图吃内存,串行化保护低配服务器），队列限 10。</p>
 *
 * @author ai-tdc
 * @date 2026-11-13
 */
@Service
public class DashboardPushExecutor {

    private static final Logger log = LoggerFactory.getLogger(DashboardPushExecutor.class);

    /** 推送时间展示格式 */
    private static final DateTimeFormatter PUSH_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    /** AI 点评输入里单卡片数据摘要的最大字符数，防 prompt 失控 */
    private static final int SUMMARY_ITEM_MAX_CHARS = 1500;

    /** 参与点评的卡片数量上限（点太多卡片 AI 会失焦） */
    private static final int SUMMARY_MAX_WIDGETS = 8;

    /** center-data 共享 Redis token 空间前缀（与 FeishuIdentityService/全站登录链路一致） */
    private static final String TOKEN_KEY_PREFIX = "center_data:token:";

    /** 截图专用临时 token TTL：单次截图用完即删，短 TTL 仅作异常残留兜底 */
    private static final Duration SCREENSHOT_TOKEN_TTL = Duration.ofMinutes(30);

    private final DashboardPushService pushService;
    private final DashboardService dashboardService;
    private final DashboardWidgetDataService widgetDataService;
    private final CdpScreenshotService screenshotService;
    private final SnapshotUrlService snapshotUrlService;
    private final FeishuService feishuService;
    private final ChatClient chatClient;
    private final StringRedisTemplate redisTemplate;
    /** 点评摘要序列化器：注册 JSR310 支持日期列（如统计周 LocalDate），日期输出 ISO 文本而非时间戳 */
    private final ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    /** 推送执行线程池（调度器与测试推送共用；单线程串行保护服务器内存） */
    private final java.util.concurrent.ThreadPoolExecutor pushPool;

    public DashboardPushExecutor(DashboardPushService pushService,
                                 DashboardService dashboardService,
                                 DashboardWidgetDataService widgetDataService,
                                 CdpScreenshotService screenshotService,
                                 SnapshotUrlService snapshotUrlService,
                                 FeishuService feishuService,
                                 ChatClient chatClient,
                                 StringRedisTemplate redisTemplate) {
        this.pushService = pushService;
        this.dashboardService = dashboardService;
        this.widgetDataService = widgetDataService;
        this.screenshotService = screenshotService;
        this.snapshotUrlService = snapshotUrlService;
        this.feishuService = feishuService;
        this.chatClient = chatClient;
        this.redisTemplate = redisTemplate;
        this.pushPool = new java.util.concurrent.ThreadPoolExecutor(1, 1, 60,
                java.util.concurrent.TimeUnit.SECONDS,
                new java.util.concurrent.LinkedBlockingQueue<>(10),
                runnable -> {
                    Thread thread = new Thread(runnable, "dashboard-push-exec");
                    thread.setDaemon(true);
                    return thread;
                });
    }

    /**
     * 执行一次推送（调度器与"发送测试"共用入口）。
     * 全量兜底：任何异常都转化为失败日志，绝不向调用线程抛出。
     */
    public void executePush(Long configId) {
        long start = System.currentTimeMillis();
        try {
            PushContext context = assembleContext(configId);
            renderAndPush(context, start);
        } catch (Exception e) {
            log.error("[DashboardPush] 推送执行失败: configId={}", configId, e);
            recordFailure(configId, start, e.getMessage());
        }
    }

    /** 投递一次异步推送（调度器到期触发与"发送测试"统一走此入口） */
    public void submitPush(Long configId) {
        pushPool.execute(() -> executePush(configId));
    }

    // -------------------------------------------------------- ① 组装阶段

    /** 组装推送上下文：配置 + 看板 + 参与推送的卡片清单 */
    PushContext assembleContext(Long configId) {
        Map<String, Object> config = pushService.getConfig(configId);
        Long dashboardId = Long.valueOf(config.get("dashboardId").toString());
        Long ownerId = pushService.queryDashboardOwnerId(dashboardId);

        Map<String, Object> dashboard = dashboardService.getDashboard(ownerId, dashboardId);
        @SuppressWarnings("unchecked")
        List<DashboardWidget> widgets = (List<DashboardWidget>) dashboard.get("widgets");

        List<Long> widgetIdFilter = pushService.parseWidgetIds(config.get("widgetIds"));
        if (widgetIdFilter != null) {
            // 白名单过滤：保持用户在卡片列表中的原始顺序
            widgets = widgets.stream()
                .filter(widget -> widgetIdFilter.contains(widget.getId()))
                .toList();
        }

        PushContext context = new PushContext();
        context.configId = configId;
        context.dashboardId = dashboardId;
        context.dashboardName = String.valueOf(dashboard.getOrDefault("name", "未命名看板"));
        context.taskName = String.valueOf(config.getOrDefault("taskName", ""));
        context.receiveType = String.valueOf(config.get("receiveType"));
        context.receiveId = String.valueOf(config.get("receiveId"));
        context.aiCommentEnabled = Integer.parseInt(String.valueOf(config.getOrDefault("aiComment", 1))) == 1;
        context.ownerId = ownerId;
        context.widgets = widgets;
        return context;
    }

    // -------------------------------------------------------- ② 取数阶段（含③④编排在 renderAndBuildCard）

    /**
     * 截图看板（截图失败返回 null，由卡片组装降级处理）。
     * 以看板 owner 身份自造临时 token 写入 center-data Redis token 空间（同飞书对话
     * 自造 token 链路）并注入页面登录态；截图目标为专用快照页——无菜单无悬浮球的
     * 干净版式，且全部卡片渲染完成后才触发截图（解决菜单入镜/截不全/加载中截屏）。
     */
    byte[] renderSnapshot(PushContext context) {
        String token = UUID.randomUUID().toString().replace("-", "");
        try {
            redisTemplate.opsForValue().set(TOKEN_KEY_PREFIX + token,
                    String.valueOf(context.ownerId), SCREENSHOT_TOKEN_TTL);
            return screenshotService.screenshotDashboard(
                    snapshotUrlService.getFrontBaseUrl(),
                    snapshotUrlService.buildSnapshotUrl(context.dashboardId), token);
        } catch (Exception e) {
            log.warn("[DashboardPush] 截图失败,降级纯数据卡片: configId={}, cause={}",
                    context.configId, e.getMessage());
            return null;
        } finally {
            redisTemplate.delete(TOKEN_KEY_PREFIX + token);
        }
    }

    /** 逐卡片取数并拼 AI 点评用的数据摘要（单卡片失败跳过,不影响整体） */
    String collectDataSummary(PushContext context) {
        StringBuilder summary = new StringBuilder();
        int included = 0;
        for (DashboardWidget widget : context.widgets) {
            if (included >= SUMMARY_MAX_WIDGETS) {
                break;
            }
            try {
                WidgetDataRequest request = new WidgetDataRequest(
                        buildDefaultFilters(widget), 1, 50, null, null);
                Object data = widgetDataService.fetchWidgetData(context.ownerId, widget.getId(), request);
                String dataJson = objectMapper.writeValueAsString(data);
                if (dataJson.length() > SUMMARY_ITEM_MAX_CHARS) {
                    dataJson = dataJson.substring(0, SUMMARY_ITEM_MAX_CHARS) + "...(截断)";
                }
                summary.append("卡片「").append(widget.getTitle()).append("」(")
                    .append(widget.getChartType()).append("): ").append(dataJson).append('\n');
                included++;
            } catch (Exception e) {
                log.warn("[DashboardPush] 卡片取数失败,跳过点评: widgetId={}, cause={}",
                        widget.getId(), e.getMessage());
            }
        }
        return summary.isEmpty() ? "（全部卡片取数失败,无数据摘要）" : summary.toString();
    }

    /**
     * 按卡片 filterSchema 组装默认过滤器（与前端 WidgetCard/KpiCardTiles 首屏口径一致）：
     * 声明 default 优先；date 类型无 default 回落近 7 天，保证带 {week}/{date_start}/{year}
     * 等参数的 SQL 在推送取数时可出数。
     */
    private Map<String, String> buildDefaultFilters(DashboardWidget widget) {
        String schema = widget.getFilterSchema();
        if (schema == null || schema.isBlank()) {
            return null;
        }
        try {
            JsonNode fields = objectMapper.readTree(schema);
            if (!fields.isArray() || fields.isEmpty()) {
                return null;
            }
            Map<String, String> filters = new LinkedHashMap<>();
            String weekAgo = LocalDate.now().minusDays(7).toString();
            for (JsonNode field : fields) {
                String name = field.path("name").asText(null);
                if (name == null || name.isBlank()) {
                    continue;
                }
                String def = field.path("default").asText(null);
                if (def != null && !def.isBlank()) {
                    filters.put(name, def);
                } else if ("date".equals(field.path("type").asText())) {
                    filters.put(name, weekAgo);
                }
            }
            return filters.isEmpty() ? null : filters;
        } catch (Exception e) {
            log.warn("[DashboardPush] filterSchema 解析失败,该卡片不带过滤器取数: widgetId={}, cause={}",
                    widget.getId(), e.getMessage());
            return null;
        }
    }

    // -------------------------------------------------------- ③ 组装阶段

    /** 生成 AI 点评文案（开关关闭或调用失败返回 null,卡片降级不带点评） */
    String generateAiComment(PushContext context, String dataSummary) {
        if (!context.aiCommentEnabled) {
            return null;
        }
        try {
            String prompt = """
                    以下是一个数据看板「%s」各卡片的实时数据摘要(JSON)。
                    请用不超过150字的中文点评：指出关键数字、最值得注意的变化或异常，并给一条简短建议。
                    要求：直接给点评正文，不要寒暄、不要复述所有数字、不要用列表格式。

                    数据摘要:
                    %s
                    """.formatted(context.dashboardName, dataSummary);
            String comment = chatClient.prompt().user(prompt).call().content();
            return comment == null || comment.isBlank() ? null : comment.trim();
        } catch (Exception e) {
            log.warn("[DashboardPush] AI 点评失败,卡片降级不带点评: configId={}, cause={}",
                    context.configId, e.getMessage());
            return null;
        }
    }

    /** 组装飞书交互卡片 JSON（截图可用则嵌图,点评可用则带点评） */
    String buildCard(PushContext context, byte[] png, String comment) {
        String elementsPart;
        if (png != null) {
            String imageKey = feishuService.uploadImage(png);
            elementsPart = """
                    {"tag":"img","img_key":"%s","alt":{"tag":"plain_text","content":"看板截图"}},
                    """.formatted(imageKey);
        } else {
            elementsPart = """
                    {"tag":"div","text":{"tag":"lark_md","content":"**本次推送截图生成失败**,请点击下方按钮查看实时看板"}},
                    """.formatted();
        }
        if (comment != null) {
            elementsPart += """
                    {"tag":"div","text":{"tag":"lark_md","content":"**AI 点评**\\n%s"}},
                    """.formatted(comment.replace("\"", "\\\"").replace("\n", "\\n"));
        }
        String cardJson = """
                {
                  "config": {"wide_screen_mode": true},
                  "header": {
                    "title": {"tag": "plain_text", "content": "%s"},
                    "template": "blue"
                  },
                  "elements": [
                    %s
                    {"tag": "hr"},
                    {"tag": "action", "actions": [{"tag": "button", "text": {"tag": "plain_text",
                      "content": "查看看板"}, "type": "primary", "url": "%s"}]},
                    {"tag": "note", "elements": [{"tag": "plain_text",
                      "content": "AI-TDC 定时推送 · %s · 任务:%s"}]}
                  ]
                }
                """.formatted(context.dashboardName + " · 定时推送", elementsPart,
                snapshotUrlService.buildDashboardUrl(context.dashboardId),
                LocalDateTime.now().format(PUSH_TIME_FORMATTER), context.taskName);
        log.debug("[DashboardPush] 卡片组装完成: configId={}, hasImage={}, hasComment={}",
                context.configId, png != null, comment != null);
        return cardJson;
    }

    // -------------------------------------------------------- ④ 推送阶段

    /** 发送卡片 + 写日志 + 回写 lastPushAt（receiveType 已在保存时校验过,这里不再分支） */
    private void pushAndLog(PushContext context, byte[] png, long start) {
        String receiveIdType = "chat".equals(context.receiveType) ? "chat_id" : "open_id";
        feishuService.sendCardMessage(receiveIdType, context.receiveId, context.cardJson);
        long costMs = System.currentTimeMillis() - start;
        pushService.insertLog(context.configId, "success", "", costMs,
                png == null ? 0 : png.length);
        pushService.updateLastPush(context.configId);
        log.info("[DashboardPush] 推送成功: configId={}, target={}({}), cost={}ms, image={}KB",
                context.configId, context.receiveType, context.receiveId, costMs,
                png == null ? 0 : png.length / 1024);
    }

    // -------------------------------------------------------- 内部编排

    /** ②→③→④ 串联：截图 + 摘要 + 点评 + 卡片 + 推送；任一步骤的产物都落到 context */
    private void renderAndPush(PushContext context, long start) {
        byte[] png = renderSnapshot(context);
        String dataSummary = collectDataSummary(context);
        String comment = generateAiComment(context, dataSummary);
        context.cardJson = buildCard(context, png, comment);
        pushAndLog(context, png, start);
    }

    /** 失败统一落日志（含 lastPushAt 回写,方便前端展示失败时间） */
    private void recordFailure(Long configId, long start, String message) {
        try {
            pushService.insertLog(configId, "failed", message == null ? "未知错误" : message,
                    System.currentTimeMillis() - start, 0);
            pushService.updateLastPush(configId);
        } catch (Exception logError) {
            log.error("[DashboardPush] 写失败日志出错: configId={}", configId, logError);
        }
    }

    // -------------------------------------------------------- 上下文对象

    /** 推送上下文：①组装阶段一次性产出终态对象,③④阶段只读使用（无跨阶段二次组装） */
    static final class PushContext {
        Long configId;
        Long dashboardId;
        String dashboardName;
        String taskName;
        String receiveType;
        String receiveId;
        boolean aiCommentEnabled;
        Long ownerId;
        List<DashboardWidget> widgets;
        /** ③组装阶段产出,④推送阶段消费 */
        String cardJson;
    }
}
