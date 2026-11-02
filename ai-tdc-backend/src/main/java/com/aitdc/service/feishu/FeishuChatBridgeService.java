package com.aitdc.service.feishu;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import com.aitdc.dto.ChatRequest;
import com.aitdc.mapper.BackendUserMapper;
import com.aitdc.model.BackendUser;
import com.aitdc.service.chat.ChatApplicationService;
import com.aitdc.service.permission.BackendOperationService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import reactor.core.publisher.Flux;

/**
 * 飞书消息 → ai-tdc 对话的桥接服务。
 *
 * <p>接收 center-data 长连接集群转发的 im.message.receive_v1 事件（飞书通道只在线上，
 * center-data 收到后 HTTP 转发到这里），完成"身份映射 → 对话 → 回复飞书"闭环：</p>
 * <ol>
 *   <li>event_id 幂等（Redis setnx，防飞书超时重推/转发重试导致重复回复）</li>
 *   <li>解析文本并清洗（群聊剥掉 @机器人 占位符）；「深度思考」/「/think」前缀触发深度思考模式，
 *       权限由 ChatApplicationService 按该用户实际权限校验，无权限时 error 帧转友好提示</li>
 *   <li>open_id → ai-tdc 身份（{@link FeishuIdentityService}），无账号则回复引导文案</li>
 *   <li>在专用线程上构造 SecurityContext（与 BearerTokenAuthenticationFilter 同口径：
 *       BackendUser principal + leaf operations authorities），复用
 *       {@link ChatApplicationService#send} 全链路（历史/记忆/工具/防编造）</li>
 *   <li>订阅 SSE 流聚合正文，回发飞书（私聊按 open_id、群聊按 chat_id）</li>
 * </ol>
 *
 * <p>线程模型：飞书事件要求 3 秒内 ack，本服务由 RelayController 同步接收后
 * 丢进专用线程池异步执行；对话耗时可达数十分钟，池队列打满时抛
 * {@link java.util.concurrent.RejectedExecutionException}，controller 返回 503
 * 让 center-data 不 ack 触发飞书重推。</p>
 *
 * @author ai-tdc
 * @date 2026-10-30
 */
@Service
public class FeishuChatBridgeService {

    private static final Logger log = LoggerFactory.getLogger(FeishuChatBridgeService.class);

    /** 飞书事件幂等 key 前缀，TTL 覆盖飞书重推窗口 */
    private static final String EVENT_DEDUP_KEY_PREFIX = "ai_tdc:feishu:event:";

    /** 会话 id 前缀：同一飞书会话固定映射同一 ai-tdc 会话，保证多轮上下文连续 */
    private static final String P2P_SESSION_PREFIX = "feishu-p2p-";
    private static final String GROUP_SESSION_PREFIX = "feishu-group-";

    /** 飞书单条消息文本上限（约 150KB），超长回复截断并提示 */
    private static final int REPLY_MAX_CHARS = 9000;

    /** 流式卡片两次内容刷新的最小间隔(ms),防止高频调用打爆飞书接口 */
    private static final long CARD_FLUSH_INTERVAL_MS = 800;

    /** 深度思考触发词前缀:消息命中任意一个即切深度思考模式,权限在 ChatApplicationService 统一校验 */
    private static final List<String> DEEP_THINKING_TRIGGERS = List.of("/think", "深度思考");

    private final FeishuIdentityService feishuIdentityService;
    private final ChatApplicationService chatApplicationService;
    private final FeishuService feishuService;
    private final FeishuReplyMarkdownFormatter replyFormatter;
    private final BackendUserMapper backendUserMapper;
    private final BackendOperationService backendOperationService;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 飞书对话专用线程池：对话是分钟级长任务，与 HTTP 线程完全隔离 */
    private final ExecutorService bridgeExecutor = new ThreadPoolExecutor(
        2, 4, 60L, TimeUnit.SECONDS,
        new LinkedBlockingQueue<>(50),
        r -> {
            Thread t = new Thread(r, "feishu-chat-bridge");
            t.setDaemon(true);
            return t;
        },
        new ThreadPoolExecutor.AbortPolicy());

    public FeishuChatBridgeService(FeishuIdentityService feishuIdentityService,
                                   ChatApplicationService chatApplicationService,
                                   FeishuService feishuService,
                                   FeishuReplyMarkdownFormatter replyFormatter,
                                   BackendUserMapper backendUserMapper,
                                   BackendOperationService backendOperationService,
                                   StringRedisTemplate redisTemplate) {
        this.feishuIdentityService = feishuIdentityService;
        this.chatApplicationService = chatApplicationService;
        this.feishuService = feishuService;
        this.replyFormatter = replyFormatter;
        this.backendUserMapper = backendUserMapper;
        this.backendOperationService = backendOperationService;
        this.redisTemplate = redisTemplate;
    }

    /**
     * 异步处理一条转发事件（controller 同步调用，内部丢线程池，不阻塞 ack）。
     *
     * @throws java.util.concurrent.RejectedExecutionException 线程池打满（controller 转 503 触发重推）
     */
    public void handleAsync(String rawEvent) {
        bridgeExecutor.execute(() -> process(rawEvent));
    }

    /**
     * 单条事件处理主流程。
     */
    private void process(String rawEvent) {
        JsonNode header;
        JsonNode event;
        try {
            JsonNode root = objectMapper.readTree(rawEvent);
            header = root.path("header");
            event = root.path("event");
        } catch (Exception e) {
            log.error("FeishuChatBridge: 事件解析失败, error={}", e.getMessage());
            return;
        }

        String eventId = header.path("event_id").asText();
        String eventType = header.path("event_type").asText();
        // 只处理收消息事件,其余事件类型 center-data 侧不应转发,忽略即可
        if (!"im.message.receive_v1".equals(eventType)) {
            return;
        }

        // 幂等:同一 event_id 只处理一次(飞书超时重推/转发重试防御)
        Boolean first = redisTemplate.opsForValue()
            .setIfAbsent(EVENT_DEDUP_KEY_PREFIX + eventId, "1", Duration.ofMinutes(10));
        if (!Boolean.TRUE.equals(first)) {
            log.info("FeishuChatBridge: 重复事件跳过, eventId={}", eventId);
            return;
        }

        JsonNode message = event.path("message");
        String chatType = message.path("chat_type").asText();
        String chatId = message.path("chat_id").asText();
        String senderOpenId = event.path("sender").path("sender_id").path("open_id").asText();
        boolean isGroup = "group".equals(chatType);

        try {
            String text = extractText(message);
            if (text.isEmpty()) {
                reply(isGroup, chatId, senderOpenId, "暂只支持文本消息,请直接输入文字。");
                return;
            }

            // 身份映射:无 ai-tdc 账号则拒绝
            FeishuIdentityService.FeishuIdentity identity = feishuIdentityService.resolve(senderOpenId);
            if (identity == null) {
                reply(isGroup, chatId, senderOpenId,
                    "未找到与当前飞书账号关联的 AI-TDC 账号,请使用企业邮箱对应的账号联系管理员开通后再试。");
                return;
            }

            // 深度思考触发词:命中前缀则剥离并标记,权限由 ChatApplicationService 按该用户实际权限校验
            boolean deepThinking = false;
            for (String trigger : DEEP_THINKING_TRIGGERS) {
                if (text.startsWith(trigger)) {
                    deepThinking = true;
                    text = text.substring(trigger.length()).trim();
                    break;
                }
            }
            if (deepThinking && text.isEmpty()) {
                reply(isGroup, chatId, senderOpenId,
                    "请在触发词后带上您的问题,例如:深度思考 最近一周歌曲播放量走势。");
                return;
            }

            runChat(identity, isGroup, chatId, senderOpenId, text, deepThinking);
        } catch (Exception e) {
            log.error("FeishuChatBridge: 事件处理失败, eventId={}, error={}", eventId, e.getMessage(), e);
            reply(isGroup, chatId, senderOpenId, "处理消息时出现异常,请稍后重试。");
        }
    }

    /**
     * 提取消息文本并清洗:群聊去掉 @机器人 的 @_user_N 占位符;非文本类型返回空串。
     */
    private String extractText(JsonNode message) throws Exception {
        if (!"text".equals(message.path("message_type").asText())) {
            return "";
        }
        String text = objectMapper.readTree(message.path("content").asText())
            .path("text").asText();
        // 群聊里 @机器人 会以 @_user_N 占位符出现在文本中,统一剥掉
        return text.replaceAll("@_user_\\d+", "").trim();
    }

    /**
     * 执行一轮对话并回复飞书(优先 CardKit 流式卡片打字机,卡片创建失败自动降级整段文本)。
     *
     * <p>在线程内构造 SecurityContext（主线程解析、Reactor 链路用 ChatExecutionRequest 传递,
     * 与 HTTP 通道行为一致),复用 ChatApplicationService.send 全链路;
     * SSE 帧按 TurnTimelineBuilder 同款规则过滤控制帧,正文累积期间节流刷新卡片内容,
     * 流结束后做终稿更新并关闭流式模式。</p>
     */
    private void runChat(FeishuIdentityService.FeishuIdentity identity,
                         boolean isGroup, String chatId, String senderOpenId,
                         String text, boolean deepThinking) {
        BackendUser user = backendUserMapper.selectByUsername(identity.email());
        List<SimpleGrantedAuthority> authorities = backendOperationService
            .queryAuthorityNamesByUserId(identity.userId()).stream()
            .map(SimpleGrantedAuthority::new)
            .toList();
        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(user, null, authorities));

        // 先建流式卡片并发到会话,拿到 card_id 才走打字机;失败降级整段回复
        String cardId = openStreamingCard(isGroup, chatId, senderOpenId);

        // CardKit 更新序号:同一卡片内单调递增(正文刷新与流式开关共用,防乱序)
        long[] cardSeq = {0L};

        try {
            String sessionId = (isGroup ? GROUP_SESSION_PREFIX : P2P_SESSION_PREFIX)
                + (isGroup ? chatId : senderOpenId);
            ChatRequest request = new ChatRequest(text, sessionId, null, deepThinking ? Boolean.TRUE : null);
            Flux<String> stream = chatApplicationService.send(request, "Bearer " + identity.token());

            StringBuilder replyBuilder = new StringBuilder();
            long[] lastFlushAt = {0L};
            // 业务拒绝(深度思考无权限/并发超限/流错误)以 error: 帧下发,记录首帧终稿转友好文案
            String[] errorFrame = {null};
            // 长回合(深度思考+多轮工具)可达数十分钟,与模型/工具超时配置对齐
            stream.doOnNext(frame -> {
                    if (isTextFrame(frame)) {
                        replyBuilder.append(frame);
                        flushStreamingCard(cardId, replyBuilder, lastFlushAt, cardSeq);
                    } else if (frame != null && frame.startsWith("error:")) {
                        errorFrame[0] = frame;
                    }
                })
                .blockLast(Duration.ofMinutes(30));

            // 终稿:先做飞书排版(echarts→表格)再截断,表格化通常比原始 JSON 更省字数;
            // 有 error 帧时正文后追加友好错误提示(权限拒绝时正文为空,只展示提示)
            String formatted = replyFormatter.format(replyBuilder.toString());
            if (errorFrame[0] != null) {
                formatted = (formatted.isBlank() ? "" : formatted + "\n\n") + friendlyErrorReply(errorFrame[0]);
            }
            deliverReply(cardId, isGroup, chatId, senderOpenId, truncateReply(formatted), cardSeq);
        } catch (Exception e) {
            log.error("FeishuChatBridge: 对话执行失败, sender={}, error={}", senderOpenId, e.getMessage(), e);
            deliverReply(cardId, isGroup, chatId, senderOpenId, "处理消息时出现异常,请稍后重试。", cardSeq);
        } finally {
            // 线程池线程复用,必须清理认证上下文
            SecurityContextHolder.clearContext();
        }
    }

    /**
     * 把 SSE error 帧(error:{"error_code":...,"error_message":...})转成飞书用户可读的文案。
     */
    private String friendlyErrorReply(String errorFrame) {
        try {
            JsonNode node = objectMapper.readTree(errorFrame.substring("error:".length()));
            String code = node.path("error_code").asText();
            String message = node.path("error_message").asText("未知错误");

            // 深度思考权限不足:引导去掉触发词重发,普通对话不受影响
            if ("permission_denied".equals(code)) {
                return "**" + message + "**\n可去掉「深度思考」触发词后重新发送,普通对话不受影响。";
            }
            return "对话失败:" + message;
        } catch (Exception e) {
            log.warn("FeishuChatBridge: error 帧解析失败,按通用文案回复, frame={}", errorFrame);
            return "对话失败,请稍后重试。";
        }
    }

    /**
     * 创建流式卡片实体并作为消息发到会话;任一步失败返回 null,由调用方降级为整段文本回复。
     */
    private String openStreamingCard(boolean isGroup, String chatId, String senderOpenId) {
        try {
            String cardId = feishuService.createStreamingCard();
            feishuService.sendCardEntityMessage(isGroup ? "chat_id" : "open_id",
                isGroup ? chatId : senderOpenId, cardId);
            return cardId;
        } catch (Exception e) {
            log.warn("FeishuChatBridge: 流式卡片创建失败,降级整段回复, error={}", e.getMessage());
            return null;
        }
    }

    /**
     * 节流刷新流式卡片正文(两次刷新至少间隔 800ms,避免高频打爆飞书接口);
     * 刷新失败只记日志不中断对话,流结束时的终稿更新兜底。
     */
    private void flushStreamingCard(String cardId, StringBuilder replyBuilder, long[] lastFlushAt, long[] cardSeq) {
        if (cardId == null || System.currentTimeMillis() - lastFlushAt[0] < CARD_FLUSH_INTERVAL_MS) {
            return;
        }
        lastFlushAt[0] = System.currentTimeMillis();
        try {
            // echarts 块转 GFM 表格(飞书不渲染 echarts),未流入完整的围栏尾部会被截断,闭合后表格出现
            feishuService.updateCardElement(cardId, replyFormatter.format(replyBuilder.toString()), ++cardSeq[0]);
        } catch (Exception e) {
            log.warn("FeishuChatBridge: 流式卡片刷新失败, error={}", e.getMessage());
        }
    }

    /**
     * 终稿投递:卡片模式做最终内容更新并关闭流式定型;降级模式整段文本回复;
     * 终稿更新失败时回退整段文本,保证用户至少能看到完整回答。
     */
    private void deliverReply(String cardId, boolean isGroup, String chatId, String senderOpenId, String text, long[] cardSeq) {
        if (cardId == null) {
            reply(isGroup, chatId, senderOpenId, text);
            return;
        }
        try {
            feishuService.updateCardElement(cardId, text, ++cardSeq[0]);
        } catch (Exception e) {
            log.warn("FeishuChatBridge: 卡片终稿更新失败,回退文本回复, error={}", e.getMessage());
            reply(isGroup, chatId, senderOpenId, text);
            return;
        }
        try {
            feishuService.setCardStreaming(cardId, false, ++cardSeq[0]);
        } catch (Exception e) {
            log.warn("FeishuChatBridge: 卡片关闭流式失败(内容已更新), error={}", e.getMessage());
        }
    }

    /**
     * 回复终稿整理:空回复给兜底文案;超长截断并提示去 Web 端查看完整内容。
     */
    private String truncateReply(String reply) {
        if (reply.isBlank()) {
            return "本轮没有生成有效回复,请换个问法或稍后重试。";
        }
        if (reply.length() > REPLY_MAX_CHARS) {
            return reply.substring(0, REPLY_MAX_CHARS)
                + "\n\n……(回复过长已截断,完整内容请在 AI-TDC Web 端会话中查看)";
        }
        return reply;
    }

    /**
     * 判断 SSE 帧是否为正文文本(规则与 TurnTimelineBuilder.feed 的过滤逻辑一致):
     * 跳过控制帧/错误帧/工具与子 agent 事件帧。
     */
    private boolean isTextFrame(String frame) {
        if (frame == null || frame.isEmpty()
            || "[DONE]".equals(frame) || "[PING]".equals(frame)
            || frame.startsWith("error:")
            || frame.startsWith("conversation_too_long:")
            || frame.startsWith("tool_call:")
            || frame.startsWith("agent:")
            || frame.startsWith("todo:")) {
            return false;
        }
        return true;
    }

    /**
     * 回复飞书:群聊按 chat_id、私聊按 open_id;回复失败只记日志(不抛出,避免干扰主流程状态)。
     */
    private void reply(boolean isGroup, String chatId, String senderOpenId, String text) {
        try {
            if (isGroup) {
                feishuService.sendTextMessage("chat_id", chatId, text);
            } else {
                feishuService.sendTextMessage("open_id", senderOpenId, text);
            }
        } catch (Exception e) {
            log.error("FeishuChatBridge: 飞书回复失败, chatId={}, sender={}, error={}", chatId, senderOpenId, e.getMessage());
        }
    }
}
