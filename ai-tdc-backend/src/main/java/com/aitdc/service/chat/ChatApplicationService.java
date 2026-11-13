package com.aitdc.service.chat;

import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import com.aitdc.dto.ChatRequest;
import com.aitdc.model.BackendUser;
import com.aitdc.model.ChatHistory;
import com.aitdc.model.ToolCallRecord;
import com.aitdc.runtime.chat.ChatExecutionMetrics;
import com.aitdc.runtime.chat.ChatExecutionRequest;
import com.aitdc.runtime.chat.ChatRuntimeExecutor;
import com.aitdc.runtime.chat.ChatUserMessageService;
import com.aitdc.runtime.chat.PreparedChatRuntime;
import com.aitdc.runtime.chat.PreparedUserMessage;
import com.aitdc.service.permission.CurrentUserService;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

/**
 * 聊天主链路应用服务。
 *
 * <p>核心职责：
 * <ol>
 *   <li>解析当前用户与认证信息</li>
 *   <li>装配 {@link ChatExecutionRequest}（含 sessionId/turnId/认证/历史/RAG 检索结果）</li>
 *   <li>交给 {@link ChatRuntimeExecutor} 准备 runtime，调用 ChatClient 流式输出</li>
 *   <li>完成后落库历史消息、写会话事件</li>
 * </ol>
 *
 * <p>认证上下文：流式链路在 Reactor 异步线程执行，原请求线程的 ThreadLocal 不会传递。
 * 因此本服务把认证信息(userId/userEmail/token)一次性解析出来，随 {@link ChatExecutionRequest}
 * 流入 Reactor 链路；工具调用时由
 * {@link com.aitdc.runtime.chat.ToolCallbackEventWrapper#populateAuthContext()}
 * 在调用线程内重新注入到 {@link com.aitdc.context.AuthContextHolder}。
 */
@Service
public class ChatApplicationService {

    private static final Logger log = LoggerFactory.getLogger(ChatApplicationService.class);
    private static final String TOKEN_EMAIL_KEY_PREFIX = "ai-tdc:token-email:";
    private static final int HISTORY_LIMIT = 20;
    /** 会话达到该轮数（user 提问数）时，软提醒用户更换新对话 */
    private static final int CONVERSATION_TURN_LIMIT = 50;
    /** 会话过长提醒事件前缀（前端据此弹出"更换新对话"提醒条，不参与正文展示） */
    private static final String CONVERSATION_TOO_LONG_PREFIX = "conversation_too_long:";
    /** 主模型失败时的降级兜底备用模型（百炼 qwen3.8-flash）。
     *  注意：深度思考（thinking）不是独立模型，通过请求里的 thinking 参数控制（见 attemptStream），
     *  百炼上 deepseek/qwen 系均支持该参数（实测生效）。 */
    private static final String FALLBACK_CHAT = "qwen3.8-flash";
    /** 从失败异常信息中提取"未注册工具名"（如 No ToolCallback found for tool name: searchTables） */
    private static final java.util.regex.Pattern UNKNOWN_TOOL_NAME_PATTERN =
        java.util.regex.Pattern.compile("No ToolCallback found for tool name: (\\S+)");
    private static final com.fasterxml.jackson.databind.ObjectMapper ERROR_MAPPER = new com.fasterxml.jackson.databind.ObjectMapper();
    /** SSE 心跳帧：每 15s 注入一条，前端识别后直接忽略 */
    private static final String SSE_PING_FRAME = "[PING]";
    /** 单用户同时进行的生成轮数上限（软限制）：超出后新发送直接返回错误事件 */
    private static final int MAX_CONCURRENT_GENERATIONS = 5;
    /** 已读水位 Redis Key 前缀：hash，field=sessionId，value=最后已读时间戳（毫秒） */
    private static final String CHAT_READ_KEY_PREFIX = "ai-tdc:chat:read:";
    /** 已读水位过期时间：90 天不活跃自动清理，避免无界增长 */
    private static final java.time.Duration CHAT_READ_TTL = java.time.Duration.ofDays(90);
    /** 正在进行的生成注册表：sessionId -> 本轮生成，用户主动停止时精准终止对应上游 */
    private final java.util.concurrent.ConcurrentHashMap<String, ActiveGeneration> activeGenerations =
        new java.util.concurrent.ConcurrentHashMap<>();

    private final ChatClient chatClient;
    /** 备用模型客户端（百炼 qwen3.8-flash）：主模型失败时自动降级 */
    private final ChatClient fallbackChatClient;

    /** 模型目录服务：降级时动态解析备用模型（模型下线自动跟随列表换代） */
    private final ModelCatalogService modelCatalogService;
    private final ChatHistoryService chatHistoryService;
    private final ChatRuntimeExecutor chatRuntimeExecutor;
    private final ChatUserMessageService chatUserMessageService;
    private final StringRedisTemplate redisTemplate;
    private final CurrentUserService currentUserService;
    private final SessionEventService sessionEventService;
    private final com.aitdc.runtime.chat.ChatHistoryCompactor chatHistoryCompactor;
    /** 子 agent 运行控制：整轮停止时联动停掉该会话全部运行中的子 agent */
    private final com.aitdc.runtime.chat.SubagentControlService subagentControlService;
    /** 编造防线：流中伪调用检测/纠偏重试/收尾 grounding 溯源（事故 fb034695 防复发） */
    private final ChatFabricationGuard fabricationGuard;
    /** 主模型请求级超时：2.0.1 的 OpenAiChatOptions.timeout 若不显式设置，请求级会回退 60s 默认值，
     *  覆盖全局 HTTP 超时配置，导致长耗时推理/工具往返被 60s 读超时掐断（P0 修复点） */
    private final java.time.Duration openaiTimeout;
    /** 备用模型请求级超时，与 fallback.timeout 的 HTTP 客户端超时保持一致 */
    private final java.time.Duration fallbackTimeout;
    /** 附件上下文：用户上传附件按类型分流转文本，追加进本轮用户消息 */
    private final AttachmentContextService attachmentContextService;

    public ChatApplicationService(ChatClient chatClient,
                                  @org.springframework.beans.factory.annotation.Qualifier("fallbackChatClient")
                                  ChatClient fallbackChatClient,
                                  ChatHistoryService chatHistoryService,
                                  ChatRuntimeExecutor chatRuntimeExecutor,
                                  ChatUserMessageService chatUserMessageService,
                                  StringRedisTemplate redisTemplate,
                                  CurrentUserService currentUserService,
                                  SessionEventService sessionEventService,
                                  com.aitdc.runtime.chat.ChatHistoryCompactor chatHistoryCompactor,
                                  com.aitdc.runtime.chat.SubagentControlService subagentControlService,
                                  ChatFabricationGuard fabricationGuard,
                                  ModelCatalogService modelCatalogService,
                                  AttachmentContextService attachmentContextService,
                                  @org.springframework.beans.factory.annotation.Value("${spring.ai.openai.timeout:3600s}")
                                  java.time.Duration openaiTimeout,
                                  @org.springframework.beans.factory.annotation.Value("${fallback.timeout:3600s}")
                                  java.time.Duration fallbackTimeout) {
        this.chatClient = chatClient;
        this.fallbackChatClient = fallbackChatClient;
        this.chatHistoryService = chatHistoryService;
        this.chatRuntimeExecutor = chatRuntimeExecutor;
        this.chatUserMessageService = chatUserMessageService;
        this.redisTemplate = redisTemplate;
        this.currentUserService = currentUserService;
        this.sessionEventService = sessionEventService;
        this.chatHistoryCompactor = chatHistoryCompactor;
        this.subagentControlService = subagentControlService;
        this.fabricationGuard = fabricationGuard;
        this.modelCatalogService = modelCatalogService;
        this.openaiTimeout = openaiTimeout;
        this.fallbackTimeout = fallbackTimeout;
        this.attachmentContextService = attachmentContextService;
    }

    public Flux<String> send(ChatRequest request, String authHeader) {
        log.info("ChatApplicationService.send() entered: message={}, conversationId={}",
            truncateForLog(request.message()),
            request.conversationId());

        // 阶段0: 深度思考权限校验（深度思考=推理模型+联网搜索，联网搜索有额外模型开支；
        // 数据库工具已与功能权限解耦全员挂载，能查什么由表授权实时决定，与此校验无关）
        if (Boolean.TRUE.equals(request.thinking()) && !currentUserService.hasDeepThinkingPermission()) {
            log.warn("ChatApplicationService.send() denied: user has no deep-thinking permission");
            return Flux.just(
                "error:" + buildErrorEvent("permission_denied", "当前用户无深度思考权限，请联系管理员开通"),
                "[DONE]");
        }

        // 阶段0.5: 单用户并发轮数软限制（防止一个用户同时跑大量生成拖垮上游模型额度）
        Integer currentUserId = currentUserService.getCurrentUserId();
        if (currentUserId != null && countActiveGenerations(currentUserId) >= MAX_CONCURRENT_GENERATIONS) {
            log.warn("ChatApplicationService.send() denied: user {} reached max concurrent generations", currentUserId);
            return Flux.just(
                "error:" + buildErrorEvent("too_many_generations",
                    "最多同时生成 " + MAX_CONCURRENT_GENERATIONS + " 个对话，请等待部分对话完成后再发送"),
                "[DONE]");
        }

        // 阶段1: 解析认证上下文(userId/userEmail/token),并落 turn_started/request_header 事件
        String sessionId = resolveSessionId(request.conversationId());
        String turnId = UUID.randomUUID().toString();
        BackendUser currentUser = currentUserService.getCurrentUser();
        Integer userId = currentUser == null ? null : currentUser.getId();
        String token = extractToken(authHeader);
        String userEmail = resolveUserEmailForRequest(
            currentUser == null ? null : currentUser.getUsername(),
            token
        );
        sessionEventService.logTurnStarted(sessionId, turnId, userId, request.message(), request.kbIds());
        sessionEventService.logRequestHeader(sessionId, turnId, userId, userEmail, token != null);

        Sinks.Many<String> sink = Sinks.many().multicast().onBackpressureBuffer();
        StringBuilder responseBuilder = new StringBuilder();
        // 时间线记录仪：按 SSE 载荷到达顺序还原"文本/工具/子agent"段落，随消息落库（content.segments）
        TurnTimelineBuilder timeline = new TurnTimelineBuilder();

        try {
            // 阶段2: 选择预设
            com.aitdc.runtime.chat.ChatRuntimePreset preset = resolvePreset(request);

            // 阶段3: 加载历史并压缩; 准备用户消息(RAG 检索); 写事件流
            com.aitdc.runtime.chat.CompactionResult compaction =
                loadHistoryAndCompact(sessionId, turnId, userId, preset, request.model());
            PreparedUserMessage preparedMsg = prepareUserMessage(request, preset, userId);
            if (preset.enableHistory()) {
                // 历史落库存用户原始消息：可视化要求等增强指令只送模型，不落库（用户不应在会话里看到）
                chatHistoryService.saveUserMessage(sessionId, userId, request.message());
            }
            sessionEventService.logUserMessage(sessionId, turnId, userId, request.message(), request.kbIds());
            sessionEventService.logRagRetrieval(sessionId, turnId, userId, preparedMsg.retrievalResult());

            // 阶段4: 组装 ExecutionRequest; 调执行器 prepare; 写 step_started 事件
            ChatExecutionRequest executionRequest = buildExecutionRequest(
                sessionId, turnId, preparedMsg, compaction, userId, userEmail, token, preset, request
            );
            PreparedChatRuntime prepared = chatRuntimeExecutor.prepare(executionRequest, sink);
            long startedAt = System.currentTimeMillis();
            sessionEventService.logStepStarted(
                sessionId, turnId, userId,
                prepared.preset().name(),
                compaction.recentHistory().size(),
                prepared.wrappedTools().size()
            );

            // 阶段5: 订阅 ChatClient 流式输出, 绑定完成/错误/取消回调
            Flux<String> stream = subscribeStream(
                prepared, responseBuilder, sessionId, turnId, userId, startedAt, sink,
                request.model(), Boolean.TRUE.equals(request.thinking()), timeline);
            // 记录仪挂在最终返回的 Flux 上旁路消费：所有下发前端的载荷（正文/tool_call/agent 事件）
            // 都流经 feed，按到达顺序还原段落；控制帧由记录仪内部过滤
            return prependConversationWarning(stream, sessionId, turnId, userId)
                .doOnNext(timeline::feed);
        } catch (RuntimeException error) {
            return Flux.error(error);
        }
    }

    /**
     * 若会话轮数达到提醒阈值，在流开头注入一条「更换新对话」软提醒事件。
     *
     * <p>非阻塞：仅追加一条带前缀的事件文本到响应流最前，不中断或改变正文输出。
     * 前端识别 {@value #CONVERSATION_TOO_LONG_PREFIX} 前缀后展示提醒条并附带"新对话"按钮。</p>
     */
    private Flux<String> prependConversationWarning(Flux<String> stream,
                                                    String sessionId, String turnId, Integer userId) {
        int turnCount = chatHistoryService.countUserMessages(sessionId, userId);
        if (turnCount < CONVERSATION_TURN_LIMIT) {
            return stream;
        }
        sessionEventService.logConversationTooLong(sessionId, turnId, userId, turnCount);
        log.info("Conversation reached {} turns, remind to start a new one: sessionId={}",
            turnCount, sessionId);
        return Flux.concat(Flux.just(CONVERSATION_TOO_LONG_PREFIX + turnCount), stream);
    }

    /**
     * 加载历史并按需压缩。
     *
     * <p>开启历史时取最近 HISTORY_LIMIT 条;长会话超阈值时把前 N 条压成摘要、
     * 保留最近 K 条原文。禁用历史的预设(eval-replay)不压缩,保证同输入同输出。
     */
    private com.aitdc.runtime.chat.CompactionResult loadHistoryAndCompact(
            String sessionId, String turnId, Integer userId,
            com.aitdc.runtime.chat.ChatRuntimePreset preset, String model) {
        List<ChatHistory> rawHistory = preset.enableHistory()
            ? chatHistoryService.getHistoryByUser(sessionId, userId, HISTORY_LIMIT)
            : java.util.Collections.emptyList();
        return preset.enableHistory()
            ? chatHistoryCompactor.compactIfNeeded(sessionId, rawHistory, userId, turnId, model)
            : com.aitdc.runtime.chat.CompactionResult.notCompacted(rawHistory);
    }

    /**
     * 准备用户消息: 走 RAG 预设时检索知识库, 否则构造空检索结果。
     *
     * <p>preset.enableRag=false 时不检索; kbIds 为空时也不检索。
     * 数据类问题时动态注入「可视化要求」，把图表指令放在最靠近本轮的 user 消息里，
     * 提升模型输出 echarts 图表的确定性（不依赖超长 system prompt 的自觉）。</p>
     */
    private PreparedUserMessage prepareUserMessage(ChatRequest request,
                                                  com.aitdc.runtime.chat.ChatRuntimePreset preset,
                                                  Integer userId) {
        boolean doRag = preset.enableRag() && request.kbIds() != null && !request.kbIds().isEmpty();
        String content = request.message();
        if (isDataQuery(content)) {
            content = content + "\n\n【可视化要求】你刚刚/即将通过工具拿到的数据若属于结构化数据（趋势、对比、占比等），"
                + "请在结论中同时输出：① 一个 ```echarts``` 数据图表（line/bar/pie 按场景选）；"
                + "② 一份精简的 GFM 表格补齐关键数值；③ 一行总结性结论。禁止只给纯文字。";
        }

        // 附件上下文注入：用户上传附件按类型分流转文本，只送模型不落历史库（与可视化要求同口径）
        String attachmentContext = attachmentContextService.buildAttachmentContext(
            request.attachmentIds(), userId == null ? null : userId.longValue());
        if (attachmentContext != null) {
            content = content + "\n\n" + attachmentContext;
        }

        return doRag
            ? chatUserMessageService.prepare(content, request.kbIds(), userId)
            : new PreparedUserMessage(content, com.aitdc.rag.RagRetrievalResult.empty());
    }

    /**
     * 判断用户问题是否属于"数据类问题"（需要可视化图表）。
     * 命中即注入可视化强指令；命中哪些数据类关键词见常量集合。
     */
    private boolean isDataQuery(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        String m = message.trim();
        return m.matches(".*(?:播放量|同比|环比|趋势|对比|份额|占比|榜单|排名|分布|变化率|增长|KPI|统计|汇总|Top|top\\d+).*");
    }

    /**
     * 组装 ExecutionRequest: 把会话/认证/历史/RAG 信息一次性写入, 产物可直接交给执行器。
     */
    private ChatExecutionRequest buildExecutionRequest(
            String sessionId, String turnId, PreparedUserMessage preparedMsg,
            com.aitdc.runtime.chat.CompactionResult compaction,
            Integer userId, String userEmail, String token,
            com.aitdc.runtime.chat.ChatRuntimePreset preset, ChatRequest request) {
        return new ChatExecutionRequest(
            sessionId,
            turnId,
            preparedMsg.content(),
            compaction.recentHistory(),
            compaction.summary(),
            userId,
            userEmail,
            token,
            SecurityContextHolder.getContext().getAuthentication(),
            preset,
            resolveSkillMention(request),
            request.pageRoute(),
            request.fabActionKey()
        );
    }

    /**
     * 归一化请求中显式指定的技能名：
     * 优先取请求 skill 字段；未传时尝试从消息末尾解析 "@技能名" 显式提及。
     */
    private String resolveSkillMention(ChatRequest request) {
        if (request.skill() != null && !request.skill().isBlank()) {
            return request.skill().trim();
        }
        if (request.message() != null) {
            String message = request.message().trim();
            java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(?:^|\\s)@([A-Za-z0-9_\\-]+)\\s*$")
                .matcher(message);
            if (matcher.find()) {
                return matcher.group(1);
            }
        }
        return null;
    }

    /**
     * 订阅 ChatClient 流式输出, 绑定完成/错误/取消回调, 返回 sink 的 Flux。
     *
     * <p>模型路由与自动降级（用户无感知）：
     * <ul>
     *   <li>全部模型同走百炼（同一 base-url/key），用户选择的模型名经 options.model 透传主客户端</li>
     *   <li>首次调用失败 → 自动降级到备用模型 qwen3.8-flash 重发</li>
     * </ul>
     *
     * <p>“深度思考”（thinking）是与模型解耦的开关，通过请求的 thinking 参数（enabled/disabled）
     * 控制，不再切换模型（见 attemptStream）。
     *
     * <p>流式链路构造集中在这里, 主方法只做编排。
     * 前端断开时显式 dispose 上游 ChatClient 流, 避免后端继续烧 token。
     */
    private Flux<String> subscribeStream(PreparedChatRuntime prepared,
                                         StringBuilder responseBuilder,
                                         String sessionId,
                                         String turnId,
                                         Integer userId,
                                         long startedAt,
                                         Sinks.Many<String> sink,
                                         String modelOverride,
                                         boolean thinking,
                                         TurnTimelineBuilder timeline) {
        java.util.concurrent.atomic.AtomicReference<reactor.core.Disposable> upstreamRef =
            new java.util.concurrent.atomic.AtomicReference<>();

        // 编造防线监听状态：流中伪调用扫描游标/纠偏额度/grounding 校验起点随链路传递
        FabricationWatch watch = buildFabricationWatch(prepared);

        // 所有模型统一走主客户端(备用客户端仅作失败降级兜底)
        attemptStream(0, false, modelOverride, thinking, prepared, responseBuilder,
            sessionId, turnId, userId, startedAt, sink, upstreamRef, null, timeline, watch);

        // 心跳:每 15s 注入一条 [PING] 帧。模型推理/工具执行期间主链路可能长时间静默,
        // 上层负载/网关会按空闲超时切断 SSE(实测:静默期必掐,持续有数据不掐),
        // 心跳保证静默期也一直有数据流动;takeUntilOther 绑定主流结束,避免心跳流永不终止
        Flux<String> heartbeat = Flux.interval(java.time.Duration.ofSeconds(15))
            .map(i -> SSE_PING_FRAME)
            .takeUntilOther(sink.asFlux().then());

        return sink.asFlux()
            .doOnCancel(() ->
                // 客户端断开(切菜单/刷新/负载切断)不再终止生成:生成与连接解耦,
                // 上游继续跑到完成并正常落库,前端可通过历史接口/断线自愈找回完整回复
                log.info("Client disconnected, generation continues in background: sessionId={}, turnId={}",
                    sessionId, turnId))
            .mergeWith(heartbeat);
    }

    /**
     * 发起一次流式调用尝试。
     *
     * @param attemptNo 尝试序号（0 起）；失败时若 attemptNo=0 统一降级到备用模型再试一次
     * @param useFallback true=备用客户端（qwen3.8-flash），false=主客户端（deepseek-v4.1-flash 默认 + 用户选模型）
     * @param model      模型名；null 表示用客户端默认模型
     * @param thinking   深度思考开关：true=enabled，false=disabled。deepseek/qwen 系请求注入 thinking 参数
     * @param prepared   已装配的运行时（消息+工具）
     * @param failureHint 非空时附加的系统提示（降级/纠偏重试场景：告知上次失败原因，避免复现同样错误）
     * @param watch      编造防线监听状态（流中伪调用检测+纠偏额度+grounding 起点）；null 表示不启用检测
     */
    private void attemptStream(int attemptNo,
                               boolean useFallback,
                               String model,
                               boolean thinking,
                               PreparedChatRuntime prepared,
                               StringBuilder responseBuilder,
                               String sessionId,
                               String turnId,
                               Integer userId,
                               long startedAt,
                               Sinks.Many<String> sink,
                               java.util.concurrent.atomic.AtomicReference<reactor.core.Disposable> upstreamRef,
                               String failureHint,
                               TurnTimelineBuilder timeline,
                               FabricationWatch watch) {
        ChatClient client = useFallback ? fallbackChatClient : chatClient;
        // 降级/纠偏重试时在消息尾部附加失败原因提示（SystemMessage），避免模型踩同一个坑
        List<org.springframework.ai.chat.messages.Message> requestMessages = prepared.messages();
        if (failureHint != null && !failureHint.isBlank()) {
            requestMessages = new java.util.ArrayList<>(requestMessages);
            requestMessages.add(new org.springframework.ai.chat.messages.SystemMessage(failureHint));
        }
        var promptSpec = client.prompt().messages(requestMessages);
        // 注意：纠偏重试不强制 tool_choice=required——Spring AI 工具循环的每次 follow-up
        // 都继承该设置，模型永远无法停止调用工具输出正文（实测撞 40 次上限，session a0dfebb1），
        // 真实调用由纠偏提示词驱动、流中/收尾零调用检测复检
        applyModelOptions(promptSpec, useFallback, model, thinking);
        if (!prepared.wrappedTools().isEmpty()) {
            promptSpec.tools(prepared.wrappedTools().toArray());
        }

        // 实际使用模型名：用于排查日志标记（降级后如实记录 fallback 默认模型）
        String effectiveModel = actualModelName(model, useFallback);

        // 记录最后一个 ChatResponse，用于提取 finish_reason / token 用量（诊断元信息，非主链路文本）
        java.util.concurrent.atomic.AtomicReference<org.springframework.ai.chat.model.ChatResponse> lastResponse =
            new java.util.concurrent.atomic.AtomicReference<>();
        // 流中附件链接缓冲器：markdown 链接可能跨 chunk 到达，逐帧替换会漏；
        // 由它延迟下发"未闭合链接中间态"，闭合的附件下载链接替换为纯文本文件名（防用户点击裸链接 401）
        AttachmentLinkStreamSanitizer linkSanitizer = new AttachmentLinkStreamSanitizer();
        // 帧级 finish_reason 采集：流末尾常是 usage-only 帧（choices 为空，token 用量在帧级元信息里），
        // 若只记 lastResponse，带 finish_reason 的内容帧会被该帧覆盖（2026-10-27 实测 reason 全 null 的根因）。
        // 每帧提取、非空即覆盖，保留最后一次非空值
        java.util.concurrent.atomic.AtomicReference<String> finishReasonRef = new java.util.concurrent.atomic.AtomicReference<>();

        reactor.core.Disposable upstream = promptSpec.stream().chatResponse()
            .doOnNext(response -> {
                lastResponse.set(response);
                try {
                    if (response != null && response.getResult() != null && response.getResult().getMetadata() != null) {
                        String frameReason = response.getResult().getMetadata().getFinishReason();
                        if (frameReason != null && !frameReason.isBlank()) {
                            finishReasonRef.set(frameReason);
                        }
                    }
                } catch (Exception ignored) {
                    // 元信息提取失败不影响主流程
                }
                org.springframework.ai.chat.messages.AssistantMessage assistant =
                    (response != null && response.getResult() != null && response.getResult().getOutput() != null)
                        ? response.getResult().getOutput()
                        : null;
                String chunk = assistant != null ? assistant.getText() : null;
                // 判空后再拼接：StringBuilder.append((String) null) 会追加字面量 "null"，
                // 残留进回复尾部与历史记录（SSE 下发本就有判空，落库之前也要拦住）
                if (chunk != null) {
                    responseBuilder.append(chunk);
                }
                if (chunk != null && !chunk.isEmpty()) {
                    // 经缓冲器下发：闭合的附件下载链接替换为纯文本，未闭合的链接中间态延迟下发
                    String emit = linkSanitizer.offer(chunk);
                    if (!emit.isEmpty()) {
                        sink.tryEmitNext(emit);
                    }
                    // P0 流中防线（伪调用 + 零调用）：检测命中即断流纠偏重试
                    if (watch != null && fabricationGuard.isEnabled()
                            && fabricationGuard.hasCorrectionBudget(watch)) {
                        // ① 流中伪调用检测：正文出现"假设返回为"等伪调用叙述即断流
                        PseudoCallHit hit = fabricationGuard.detectTextualPseudoCall(
                            responseBuilder, watch.getScanOffset().get());
                        if (hit != null && upstreamRef.get() != null) {
                            handlePseudoCallIntercepted(hit, useFallback, model, thinking, prepared,
                                responseBuilder, sessionId, turnId, userId, startedAt, sink, upstreamRef,
                                timeline, watch);
                            return;
                        }
                        if (hit == null) {
                            // 游标推进（保留重叠窗口防特征词跨帧截断）；命中但上游未就绪时游标不动，下帧重试拦截
                            watch.getScanOffset().set(
                                Math.max(0, responseBuilder.length() - ChatFabricationGuard.SCAN_OVERLAP));
                        }
                        // ② 流中零调用检测：尚无真实工具调用时正文/thinking 已冒出多组大数值
                        //    → 大概率正在编造（收尾才拦的话编造正文已流式展示几十秒），提前断流；
                        //    触发时先核实工具记录为空再拦（防误杀正常调过工具的回答）
                        if (!watch.isToolCalled() && !watch.isRagInjected()
                                && fabricationGuard.detectZeroCallInStream(responseBuilder, watch)) {
                            if (chatRuntimeExecutor.collectToolCallRecords(prepared.wrappedTools()).isEmpty()) {
                                if (upstreamRef.get() != null) {
                                    handleZeroCallIntercepted(useFallback, model, thinking, prepared,
                                        responseBuilder, sessionId, turnId, userId, startedAt, sink,
                                        upstreamRef, timeline, watch);
                                    return;
                                }
                            } else {
                                // 已有真实工具调用：置位后不再做流中零调用检测
                                watch.markToolCalled();
                            }
                        }
                    }
                }
            })
            .doOnComplete(() -> {
                // 流尾冲洗缓冲器残留（含流尾才闭合的附件链接替换），先于 [DONE] 下发
                String pendingTail = linkSanitizer.flush();
                if (!pendingTail.isEmpty()) {
                    sink.tryEmitNext(pendingTail);
                }
                handleCompletion(
                    prepared, responseBuilder, sessionId, turnId, userId, startedAt, sink,
                    effectiveModel, useFallback, model, thinking, lastResponse.get(), finishReasonRef.get(),
                    timeline, watch, upstreamRef
                );
            })
            .doOnError(error -> {
                // 首次失败 → 统一降级到备用模型 qwen3.8-flash 重发（用户无感知）
                if (attemptNo == 0) {
                    log.warn("Model call failed, degrading to fallback model: sessionId={}, turnId={}, error={}",
                        sessionId, turnId, error.getMessage());
                    if (!useFallback) {
                        String notice = "\n\n> ⚠️ 主模型调用失败，已自动切换备用模型重新回答…\n\n";
                        responseBuilder.append(notice);
                        sink.tryEmitNext(notice);
                    }
                    // 降级提示 = 失败原因 + 本轮已执行工具进度：
                    // 主模型可能死在工具已真实执行之后（建群/查数），而重发历史不含本轮工具结果，
                    // 备用模型看不到这些事实会从头重来甚至重复执行副作用（实测重复建群）
                    String fallbackHint = buildFallbackHint(error.getMessage());
                    String progressHint = buildTurnProgressHint(prepared);
                    if (!progressHint.isBlank()) {
                        fallbackHint = fallbackHint == null ? progressHint : fallbackHint + progressHint;
                    }
                    // 备用模型动态解析：从模型列表选 flash 模型（写死模型名会随厂商下线失效），
                    // 解析失败由 resolveFallbackModelName 回退写死的 FALLBACK_CHAT 兜底
                    attemptStream(1, true, resolveFallbackModelName(model), thinking, prepared, responseBuilder,
                        sessionId, turnId, userId, startedAt, sink, upstreamRef,
                        fallbackHint, timeline, watch);
                    return;
                }
                handleError(prepared, responseBuilder, sessionId, turnId, userId, startedAt, error, sink,
                    effectiveModel, thinking, lastResponse.get(), finishReasonRef.get(), timeline);
            })
            .subscribe();
        upstreamRef.set(upstream);
        // 注册进行中的生成:用户主动停止时按 sessionId 精准终止(降级重试时覆盖为新上游)
        activeGenerations.put(sessionId, new ActiveGeneration(
            sessionId, turnId, userId, upstream, sink, responseBuilder, prepared, startedAt, effectiveModel,
            timeline));
    }

    /**
     * 流中伪调用拦截：断开当前上游、下发中断说明、注入纠偏提示后重跑。
     *
     * <p>调用前提：检测命中且上游已注册（upstreamRef 非空）。断开是 cancel 语义，
     * 之后的帧与完成/错误回调均不会触发，重跑由本方法负责发起。</p>
     */
    private void handlePseudoCallIntercepted(PseudoCallHit hit,
                                             boolean useFallback,
                                             String model,
                                             boolean thinking,
                                             PreparedChatRuntime prepared,
                                             StringBuilder responseBuilder,
                                             String sessionId,
                                             String turnId,
                                             Integer userId,
                                             long startedAt,
                                             Sinks.Many<String> sink,
                                             java.util.concurrent.atomic.AtomicReference<reactor.core.Disposable> upstreamRef,
                                             TurnTimelineBuilder timeline,
                                             FabricationWatch watch) {
        log.warn("Pseudo-call detected in stream, intercepting: sessionId={}, turnId={}, phrase={}, offset={}",
            sessionId, turnId, hit.phrase(), hit.matchStart());
        watch.markIntercepted();
        watch.getCorrectionCount().incrementAndGet();

        // 断开当前上游（cancel：不再有后续帧，完成/错误回调不触发）
        reactor.core.Disposable upstream = upstreamRef.get();
        if (upstream != null && !upstream.isDisposed()) {
            upstream.dispose();
        }

        // 中断说明不下发 SSE、不进正文（用户无需感知，工程纠偏即可）；
        // 纠偏后的新回答起点 = 当前正文末尾（编造正文已流式发出不可撤，grounding 只校验新回答）
        watch.setRetryStartOffset(responseBuilder.length());
        watch.getScanOffset().set(Math.max(0, responseBuilder.length() - ChatFabricationGuard.SCAN_OVERLAP));
        // 流中零调用检测同样只统计纠偏后的新文本
        watch.resetZeroCallStreamScan(responseBuilder.length());

        sessionEventService.logFabricationGuard(sessionId, turnId, userId, "intercepted_retry",
            hit.phrase(), "offset=" + hit.matchStart());
        // 纠偏重试：沿用当前模型（伪调用非连接故障），纠偏提示让模型明确"文本模拟调用无效"
        attemptStream(1, useFallback, model, thinking, prepared, responseBuilder,
            sessionId, turnId, userId, startedAt, sink, upstreamRef,
            fabricationGuard.buildCorrectionHint(), timeline, watch);
    }

    /**
     * 流中零调用拦截：尚无真实工具调用时正文已冒出多组大数值（正在编造），
     * 断开当前上游、下发中断说明、注入零调用纠偏提示后重跑。
     *
     * <p>与伪调用拦截同构；调用前提同（upstreamRef 已注册、工具记录已核实为空）。
     * 提前到流中拦截的原因：收尾才拦的话编造正文已流式渲染给用户几十秒（session a0dfebb1 实测 6622 字符/35 秒）。</p>
     */
    private void handleZeroCallIntercepted(boolean useFallback,
                                           String model,
                                           boolean thinking,
                                           PreparedChatRuntime prepared,
                                           StringBuilder responseBuilder,
                                           String sessionId,
                                           String turnId,
                                           Integer userId,
                                           long startedAt,
                                           Sinks.Many<String> sink,
                                           java.util.concurrent.atomic.AtomicReference<reactor.core.Disposable> upstreamRef,
                                           TurnTimelineBuilder timeline,
                                           FabricationWatch watch) {
        log.warn("Zero-call fabrication detected in stream, intercepting: sessionId={}, turnId={}, significantNumbers={}",
            sessionId, turnId, watch.getSignificantCount().get());
        watch.markIntercepted();
        watch.getCorrectionCount().incrementAndGet();

        // 断开当前上游（cancel：不再有后续帧，完成/错误回调不触发）
        reactor.core.Disposable upstream = upstreamRef.get();
        if (upstream != null && !upstream.isDisposed()) {
            upstream.dispose();
        }

        // 中断说明不下发 SSE、不进正文（用户无需感知，工程纠偏即可）；
        // 纠偏后的新回答起点 = 当前正文末尾，检测/校验游标全部跳到新起点
        watch.setRetryStartOffset(responseBuilder.length());
        watch.getScanOffset().set(Math.max(0, responseBuilder.length() - ChatFabricationGuard.SCAN_OVERLAP));
        // 纠偏后的新回答重新计数（若又编造且额度未尽，仍可再拦）
        watch.resetZeroCallStreamScan(responseBuilder.length());

        sessionEventService.logFabricationGuard(sessionId, turnId, userId, "zero_call_intercepted_retry",
            null, "no tool call while significant numbers appearing in stream, offset=" + responseBuilder.length());
        // 纠偏重试：沿用当前模型，提示词要求真实调用工具后作答（不强制 required，防撞工具上限）
        attemptStream(1, useFallback, model, thinking, prepared, responseBuilder,
            sessionId, turnId, userId, startedAt, sink, upstreamRef,
            fabricationGuard.buildZeroCallCorrectionHint(), timeline, watch);
    }

    /**
     * 从装配好的消息列表创建编造防线监听状态：
     * 取最后一条 user 消息做意图判定，消息含 RAG 参考资料时跳过零调用检测（引用文档数据合法）。
     * 同时构建历史溯源数字集（user+assistant 消息全部数字），零调用检测 v2 据此豁免
     * "跨轮引用历史真实数据"的合法总结（2026-10-21 事故：纯总结轮被误拦引发全量重查）。
     */
    private FabricationWatch buildFabricationWatch(PreparedChatRuntime prepared) {
        String userText = null;
        for (org.springframework.ai.chat.messages.Message message : prepared.messages()) {
            if (message instanceof org.springframework.ai.chat.messages.UserMessage userMessage) {
                userText = userMessage.getText();
            }
        }
        boolean ragInjected = userText != null && userText.contains("参考资料");
        FabricationWatch watch = new FabricationWatch(userText, ragInjected);
        watch.setHistoryNumbers(fabricationGuard.buildHistoryNumberSet(prepared.messages()));
        return watch;
    }

    /**
     * 解析实际调用到的模型名，用于排查日志标注。
     */
    private static String actualModelName(String model, boolean useFallback) {
        if (model != null && !model.isBlank()) {
            return model;
        }
        return useFallback ? FALLBACK_CHAT : null;
    }

    /**
     * 构造降级重试时附加给备用模型的失败原因提示，避免其原样重发后复现同样错误。
     *
     * <p>若是"调用了不存在的工具"类失败，明确点名该工具并引导改用 search_tools/call_tool；
     * 其他失败附带截断后的错误信息。信息异常时返回 null（不附加提示，行为与旧逻辑一致）。</p>
     */
    private static String buildFallbackHint(String errorMessage) {
        if (errorMessage == null || errorMessage.isBlank()) {
            return null;
        }

        String detail = errorMessage.length() > 300 ? errorMessage.substring(0, 300) : errorMessage;
        java.util.regex.Matcher matcher = UNKNOWN_TOOL_NAME_PATTERN.matcher(errorMessage);
        String toolGuidance = matcher.find()
            ? "请勿再调用工具 " + matcher.group(1)
                + "（该工具不存在或当前模式不可用），需要类似能力时先用 search_tools 检索再用 call_tool 调用。"
            : "请避免触发同样的错误。";
        return "上一次模型调用因错误中断：" + detail + "。" + toolGuidance
            + "请基于已有信息继续完成用户的请求。";
    }

    /**
     * 解析降级备用模型：模型迭代快，写死的备用模型名会随厂商下线失效——
     * 从模型列表动态选 flash 模型（异厂商/qwen 系优先，详见 ModelCatalogService.resolveFallbackModel），
     * 列表不可用且无候选时维持写死的 FALLBACK_CHAT 兜底。
     */
    private String resolveFallbackModelName(String primaryModel) {
        String resolved = modelCatalogService.resolveFallbackModel(primaryModel);
        return resolved != null && !resolved.isBlank() ? resolved : FALLBACK_CHAT;
    }

    /**
     * 构造降级重试时的"本轮已完成动作"提示（拼在 buildFallbackHint 之后）。
     *
     * <p>重发的历史只含轮次开始前的消息，本轮流式中已执行的工具调用与结果
     * 都在 Spring AI 内部循环里、不进历史——备用模型看不到这些事实。
     * 此处从工具包装器收集本轮调用记录注入 SystemMessage，
     * 让备用模型基于已发生的事实继续回答（如"群已建好：xxx"），而非重复调用副作用工具。</p>
     */
    private String buildTurnProgressHint(PreparedChatRuntime prepared) {
        List<com.aitdc.model.ToolCallRecord> records =
            chatRuntimeExecutor.collectToolCallRecords(prepared.wrappedTools());
        if (records.isEmpty()) {
            return "";
        }

        StringBuilder progress = new StringBuilder(
            "\n\n此外，本轮对话中以下工具已真实执行完毕（副作用已发生，结果可信）：");
        boolean hasFinished = false;
        for (com.aitdc.model.ToolCallRecord record : records) {
            // running 状态的调用未完成，不注入以免误导备用模型
            if ("running".equals(record.getStatus())) {
                continue;
            }
            hasFinished = true;
            progress.append("\n- ").append(record.getName())
                .append("[").append(record.getStatus()).append("]");
            if (record.getResult() != null && !record.getResult().isBlank()) {
                progress.append("：").append(record.getResult());
            }
        }
        if (!hasFinished) {
            return "";
        }
        progress.append("\n请基于以上已完成动作直接组织回答（例如群已建则直接告知群名），不要重复调用这些工具。");
        return progress.toString();
    }

    /**
     * 从最后一个 ChatResponse 提取 finish_reason 与 token 用量（诊断元信息）。
     *
     * <p>不同模型通道对元信息 key 不完全一致，这里做多 key 兜底提取，
     * 提不到就返回 null，不影响主链路文本与落库。</p>
     *
     * @return 形如 {reason, promptTokens, completionTokens, totalTokens} 的不可变对象
     */
    private static ModelTraceInfo extractModelTrace(org.springframework.ai.chat.model.ChatResponse response) {
        if (response == null) {
            return ModelTraceInfo.empty();
        }
        String reason = null;
        try {
            // finish_reason 通常在 Generation 元信息里（OpenAI 客户端）。
            // 2026-10-22 修复：此前只记录白名单内的值，百炼/DeepSeek 返回的其他可读值
            // （大小写变体或厂商自定义）被静默丢弃，导致库里 finish_reason 全为 null、
            // 中断/截断无法归因；观测字段应无条件记录原始值
            org.springframework.ai.chat.metadata.ChatGenerationMetadata genMeta = response.getResult() == null
                ? null : response.getResult().getMetadata();
            if (genMeta != null && genMeta.getFinishReason() != null && !genMeta.getFinishReason().isBlank()) {
                reason = genMeta.getFinishReason();
            }
        } catch (Exception ignored) {
            // 提取失败不影响主流程
        }
        Integer prompt = null, completion = null, total = null;
        try {
            // token 用量通常在 ChatResponse 顶层元信息
            var usage = response.getMetadata().getUsage();
            if (usage != null) {
                prompt = usage.getPromptTokens();
                completion = usage.getCompletionTokens();
                total = usage.getTotalTokens();
            }
        } catch (Exception ignored) {
            // 提取失败不影响主流程
        }
        return new ModelTraceInfo(reason, prompt, completion, total);
    }

    /** 模型调用诊断元信息（不可变传输对象） */
    private record ModelTraceInfo(String reason, Integer prompt, Integer completion, Integer total) {
        static ModelTraceInfo empty() {
            return new ModelTraceInfo(null, null, null, null);
        }
    }

    /**
     * 把模型名与深度思考开关落到 ChatClient 的请求 options 上。
     *
     * <p>百炼上 deepseek/qwen 系通过 OpenAiChatOptions 的 extraBody 注入 thinking 参数
     * （{"type":"enabled/disabled"}），与模型选择解耦；其他厂商模型不注入该参数。</p>
     *
     * <p>timeout 必须在请求级 options 显式设置：2.0.1 中每次新建 builder 时该字段为空，
     * 生效值会回退到 60s 默认值，把全局配置的 3600s 覆盖掉，长耗时推理被读超时掐断。</p>
     *
     * <p>不注入 tool_choice=required：Spring AI 工具循环的每次 follow-up 都会继承该设置，
     * 模型永远无法停止调用工具输出正文（实测撞 40 次上限，session a0dfebb1）。</p>
     */
    private void applyModelOptions(
            org.springframework.ai.chat.client.ChatClient.ChatClientRequestSpec promptSpec,
            boolean useFallback, String model, boolean thinking) {
        org.springframework.ai.openai.OpenAiChatOptions.Builder builder =
            org.springframework.ai.openai.OpenAiChatOptions.builder()
                .timeout(useFallback ? fallbackTimeout : openaiTimeout);
        if (model != null && !model.isBlank()) {
            builder.model(model);
        }
        // 百炼上 deepseek/qwen 系的思考模式由 thinking 参数开关控制(实测两种模型均生效);
        // 其他厂商(glm/kimi/MiniMax)不注入,避免未知参数兼容性风险
        String modelLower = model == null ? "" : model.toLowerCase();
        if (modelLower.startsWith("deepseek") || modelLower.startsWith("qwen")) {
            builder.extraBody(java.util.Map.of("thinking",
                java.util.Map.of("type", thinking ? "enabled" : "disabled")));
        }
        // Spring AI 2.0 的 options(...) 泛型要求 ChatOptions.Builder<?>，直接传 builder 而非 builder.build()
        promptSpec.options(builder);
    }

    public List<ChatHistory> history(String sessionId, Integer limit) {
        return chatHistoryService.getHistoryByUser(sessionId, currentUserService.getCurrentUserId(), limit);
    }

    public com.aitdc.vo.SessionPageVo sessions(int pageNum, int pageSize, String keyword) {
        Integer userId = currentUserService.getCurrentUserId();
        List<ChatHistory> records = chatHistoryService.listUserSessions(userId, pageNum, pageSize, keyword);
        long total = chatHistoryService.countUserSessions(userId, keyword);
        List<com.aitdc.vo.ChatHistoryVo> list = records.stream()
            .map(com.aitdc.vo.ChatHistoryVo::from)
            .toList();
        enrichUnreadFlags(list, userId);
        return new com.aitdc.vo.SessionPageVo(list, total, pageNum, pageSize);
    }

    /**
     * 批量装配会话未读标记：会话最近活跃时间 > 该用户已读水位 即为未读。
     *
     * <p>已读水位存 Redis hash（ai-tdc:chat:read:{userId}），一次读出整页比对，无 N+1；
     * 正在生成中的会话不标未读（AI 回复尚未落库，用户此刻通常正看着该会话）。
     * 水位缺失视为未读（该用户从未打开过该会话）。</p>
     */
    private void enrichUnreadFlags(List<com.aitdc.vo.ChatHistoryVo> list, Integer userId) {
        if (userId == null || list.isEmpty()) {
            return;
        }
        String readKey = CHAT_READ_KEY_PREFIX + userId;
        // 用户从未上报过任何已读水位（水位体系上线后首次进入）：全部视为已读，
        // 避免存量历史会话首屏全部误标未读
        if (!Boolean.TRUE.equals(redisTemplate.hasKey(readKey))) {
            return;
        }
        java.util.Map<Object, Object> readWatermarks = redisTemplate.opsForHash().entries(readKey);
        java.time.ZoneId zone = java.time.ZoneId.systemDefault();
        // 已读基线 = 用户最早的水位时间：最后活跃早于基线的存量会话一律视为已读
        //（水位体系启用前不存在"未读"概念），基线之后的新消息仍按各会话水位逐条判定
        java.time.LocalDateTime baseline = readWatermarks.values().stream()
            .map(v -> parseReadWatermark(v, zone))
            .filter(java.util.Objects::nonNull)
            .min(java.time.LocalDateTime::compareTo)
            .orElse(null);
        if (baseline == null) {
            return;
        }
        for (com.aitdc.vo.ChatHistoryVo vo : list) {
            // 正在生成中的会话不标未读：AI 回复尚未落库，用户此刻通常正看着该会话
            if (activeGenerations.containsKey(vo.getSessionId())) {
                vo.setUnread(false);
                continue;
            }
            Object watermark = readWatermarks.get(vo.getSessionId());
            // 水位缺失：最后活跃晚于基线（基线后收到新消息且未打开过）= 未读，否则视为已读
            if (watermark == null) {
                vo.setUnread(vo.getCreatedAt() != null && vo.getCreatedAt().isAfter(baseline));
                continue;
            }
            if (vo.getCreatedAt() == null) {
                vo.setUnread(false);
                continue;
            }
            java.time.LocalDateTime watermarkTime = parseReadWatermark(watermark, zone);
            // 水位值异常按未读兜底，不影响列表展示
            vo.setUnread(watermarkTime == null || vo.getCreatedAt().isAfter(watermarkTime));
        }
    }

    /** 解析 Redis 水位值（毫秒时间戳字符串）为 LocalDateTime，格式异常返回 null */
    private java.time.LocalDateTime parseReadWatermark(Object watermark, java.time.ZoneId zone) {
        try {
            return java.time.LocalDateTime.ofInstant(
                java.time.Instant.ofEpochMilli(Long.parseLong(watermark.toString())), zone);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 查询当前用户正在进行的生成列表（前端历史抽屉「生成中」转圈 + 完成检测轮询用）。
     */
    public List<com.aitdc.vo.ActiveGenerationVo> listActiveGenerations() {
        Integer userId = currentUserService.getCurrentUserId();
        return activeGenerations.values().stream()
            .filter(g -> userId != null && userId.equals(g.userId()))
            .map(g -> new com.aitdc.vo.ActiveGenerationVo(g.sessionId(), g.startedAt()))
            .toList();
    }

    /**
     * 上报会话已读水位（前端每次打开会话时调用），用于服务端持久化未读判定。
     */
    public void markSessionRead(String sessionId) {
        Integer userId = currentUserService.getCurrentUserId();
        if (userId == null) {
            return;
        }
        String key = CHAT_READ_KEY_PREFIX + userId;
        redisTemplate.<String, String>opsForHash()
            .put(key, sessionId, String.valueOf(System.currentTimeMillis()));
        redisTemplate.expire(key, CHAT_READ_TTL);
    }

    /** 统计某用户当前正在进行的生成轮数（并发软限制用） */
    private long countActiveGenerations(Integer userId) {
        return activeGenerations.values().stream()
            .filter(g -> userId.equals(g.userId()))
            .count();
    }

    /**
     * 定位某会话在历史分页列表中的页码（前端打开历史抽屉时直接定位当前会话用）。
     *
     * <p>会话不存在（如本地新建未发消息的新对话）时返回第 1 页。
     */
    public com.aitdc.vo.SessionLocateVo locateSession(String sessionId, int pageSize) {
        Integer userId = currentUserService.getCurrentUserId();
        return new com.aitdc.vo.SessionLocateVo(
            chatHistoryService.locateSessionPage(userId, sessionId, pageSize));
    }

    public void clearSession(String sessionId) {
        chatHistoryService.clearHistoryByUser(sessionId, currentUserService.getCurrentUserId());
        // 会话删除时清理子 agent 运行状态，避免注册表残留
        subagentControlService.clearSession(sessionId);
    }

    /**
     * 会话 fork：从已有会话分叉出新会话，保留最新 N 条历史。
     *
     * @param sourceSessionId 源会话 id
     * @param keepCount       保留的最新 N 条历史（null 时默认 10）
     * @param targetSessionId 目标会话 id（null 时后端生成 UUID）
     * @return fork 结果（含新会话 id 与实际复制行数）
     */
    public com.aitdc.vo.SessionForkResultVo forkSession(String sourceSessionId, Integer keepCount, String targetSessionId) {
        int effectiveKeep = keepCount == null || keepCount <= 0 ? 10 : keepCount;
        String effectiveTarget = (targetSessionId == null || targetSessionId.isBlank())
                ? UUID.randomUUID().toString() : targetSessionId;
        Integer userId = currentUserService.getCurrentUserId();
        int forkedCount = chatHistoryService.forkSession(sourceSessionId, effectiveTarget, userId, effectiveKeep);
        return new com.aitdc.vo.SessionForkResultVo(sourceSessionId, effectiveTarget, forkedCount);
    }

    /**
     * 查询会话事件轨迹。
     *
     * <p>供前端调试面板展示一轮对话的完整运行轨迹：
     * turn_started → message_user → rag_retrieval → tool_call → tool_result → assistant_message → turn_finished。
     *
     * <p>先做会话归属校验：仅当该会话在当前用户下存在历史记录才放行，
     * 否则返回空列表，避免跨用户越权读取他人会话事件。</p>
     */
    public List<com.aitdc.model.AgentSessionEvent> trace(String sessionId, int limit) {
        Integer userId = currentUserService.getCurrentUserId();
        // 会话归属门卫：查不到该会话属于当前用户的历史，直接视为无权访问
        if (userId == null
                || chatHistoryService.getHistoryByUser(sessionId, userId, 1).isEmpty()) {
            return List.of();
        }
        return sessionEventService.listBySessionId(sessionId, limit);
    }

    /**
     * 查询会话上下文用量（前端「上下文管理 Drawer」展示）。
     */
    public com.aitdc.vo.ContextUsageVo getContextUsage(String sessionId, String model) {
        Integer userId = currentUserService.getCurrentUserId();
        var usage = chatHistoryCompactor.queryContextUsage(sessionId, userId, model);
        int turnCount = chatHistoryService.countUserMessages(sessionId, userId);
        return new com.aitdc.vo.ContextUsageVo(
            usage.usedTokens(), usage.maxTokens(), usage.ratio(), usage.messageCount(), turnCount
        );
    }

    /**
     * 手动压缩会话上下文（前端「上下文管理 Drawer」压缩按钮触发）。
     */
    public com.aitdc.vo.CompactionResultVo manualCompact(String sessionId, String model) {
        Integer userId = currentUserService.getCurrentUserId();
        String turnId = UUID.randomUUID().toString();
        var result = chatHistoryCompactor.manualCompact(sessionId, userId, turnId, model);
        return new com.aitdc.vo.CompactionResultVo(
            result.compacted(),
            result.summary(),
            result.originalSize(),
            result.compactedSize(),
            result.recentHistory() == null ? 0 : result.recentHistory().size()
        );
    }

    /**
     * 流正常完成的收尾处理：grounding 溯源、零调用编造疑似纠偏重试、工具摘要入历史、落库与事件。
     *
     * @param model      实际生效模型名（落库/指标展示口径，降级后为 fallback 模型）
     * @param useFallback 当前是否运行在备用客户端（零调用纠偏重试保持同一客户端）
     * @param retryModel 纠偏重试时传给 attemptStream 的模型名（与伪调用重试同语义：沿用当前模型）
     */
    private void handleCompletion(PreparedChatRuntime prepared,
                                  StringBuilder responseBuilder,
                                  String sessionId,
                                  String turnId,
                                  Integer userId,
                                  long startedAt,
                                  Sinks.Many<String> sink,
                                  String model,
                                  boolean useFallback,
                                  String retryModel,
                                  boolean thinking,
                                  org.springframework.ai.chat.model.ChatResponse lastResponse,
                                  String finishReasonOverride,
                                  TurnTimelineBuilder timeline,
                                  FabricationWatch watch,
                                  java.util.concurrent.atomic.AtomicReference<reactor.core.Disposable> upstreamRef) {
        List<ToolCallRecord> toolCalls = chatRuntimeExecutor.collectToolCallRecords(prepared.wrappedTools());
        ModelTraceInfo trace = extractModelTrace(lastResponse);
        // 帧级采集值优先：lastResponse 可能是 usage-only 帧（无 finish_reason），此时用流中最后一次非空值兜底
        String finishReason = finishReasonOverride != null ? finishReasonOverride : trace.reason();
        ChatExecutionMetrics metrics = chatRuntimeExecutor.buildMetrics(
            prepared.preset().name(),
            startedAt,
            toolCalls.size(),
            model,
            thinking,
            finishReason,
            trace.prompt(),
            trace.completion(),
            trace.total()
        );
        activeGenerations.remove(sessionId);

        // 结论收敛兜底：发生过工具调用但正文不含结论标记、又像"思考性收尾"时，
        // 追加一段说明，避免"全篇思考、没有结论"就结束（深度思考模式下常见）。
        // 兜底文案只写 responseBuilder 不走 SSE，这里按长度差同步进时间线，保证落库一致
        int beforeLen = responseBuilder.length();
        appendConclusionFallback(responseBuilder, toolCalls);
        if (responseBuilder.length() > beforeLen) {
            timeline.appendText(responseBuilder.substring(beforeLen));
        }

        // P0 编造防线收尾（非阻断，只落事件做观测与回归）：
        // grounding 数字溯源：纠偏重试场景只校验新回答（retryStartOffset 起），未纠偏校验全文；
        // 历史溯源集并入命中集，跨轮引用历史真实数据不算可疑样本
        int groundingFrom = watch == null ? 0 : watch.getRetryStartOffset();
        if (fabricationGuard.isEnabled() && fabricationGuard.isGroundingCheckEnabled()) {
            GroundingResult grounding = fabricationGuard.checkGrounding(
                responseBuilder.toString(), toolCalls, groundingFrom, watch);
            sessionEventService.logGroundingCheck(sessionId, turnId, userId, grounding,
                watch != null && watch.isIntercepted(), groundingFrom);
            if (grounding.significantSuspiciousCount() > 0) {
                log.info("Grounding check found suspicious numbers: sessionId={}, turnId={}, significant={}, samples={}",
                    sessionId, turnId, grounding.significantSuspiciousCount(), grounding.significantSamples());
            }
        }

        // 零调用编造疑似检测（流中版兜底）：流中拦截在前，此处抓漏网
        // （数字不足流中阈值 4 但 ≥2、或流中检测时工具已执行等场景）。
        // 零工具调用 + 正文多组大数值 → 下发中断说明并纠偏重试；
        // RAG 会话排除（回答引用文档数据合法）；纠偏额度用尽后降级为只落事件（防死循环）。
        if (fabricationGuard.isEnabled() && watch != null && !watch.isRagInjected()
                && toolCalls.isEmpty()
                && fabricationGuard.isZeroCallFabricationSuspected(responseBuilder.toString(), watch)) {
            if (fabricationGuard.hasCorrectionBudget(watch)) {
                log.warn("Zero-call fabrication suspected, correcting: sessionId={}, turnId={}", sessionId, turnId);
                watch.getCorrectionCount().incrementAndGet();
                // 中断说明不下发 SSE、不进正文（用户无需感知，工程纠偏即可）
                watch.setRetryStartOffset(responseBuilder.length());
                // 重置流中零调用扫描状态（纠偏后的新回答重新计数，防旧编造数字残留触发循环拦截）
                watch.resetZeroCallStreamScan(responseBuilder.length());
                sessionEventService.logFabricationGuard(sessionId, turnId, userId, "zero_call_intercepted_retry",
                    null, "0 tool calls with significant numbers in answer (final-check), correcting with hint",
                    finishReason);
                // 收尾纠偏重试：本轮尚未落库/落 turn_finished，由重跑后的收尾统一落
                attemptStream(1, useFallback, retryModel, thinking, prepared, responseBuilder,
                    sessionId, turnId, userId, startedAt, sink, upstreamRef,
                    fabricationGuard.buildZeroCallCorrectionHint(), timeline, watch);
                return;
            }
            // 纠偏额度用尽仍零调用：放行并落观测事件（不阻断，grounding 已记录可疑样本）
            log.warn("Zero-call fabrication suspected but correction budget exhausted: sessionId={}, turnId={}",
                sessionId, turnId);
            sessionEventService.logFabricationGuard(sessionId, turnId, userId, "zero_call_suspected",
                null, "0 tool calls with significant numbers in answer, correction budget exhausted",
                finishReason);
        }

        // 零调用"完成声称/空正文/thinking 未闭合"拦截（2026-10-26 事故补漏 + 2026-10-27 bug.md 事故补漏）：
        // 旧防线只查编造数字，查不出：①"零工具调用却声称已更新/已生效/验证通过"（把上轮 thinking
        // 里的计划幻觉成已执行）；② thinking 早停导致的空正文；③ 流正常结束但停在未闭合的
        // <thinking> 块里（2026-10-27 事故：thinking 写着"工具调用成功 total=60818"就截断，
        // finish_reason=stop 无法归因，未闭合是早停的确定性结构特征）。
        // 命中即纠偏重试，要求真实调用工具并读回结果后再汇报；
        // RAG 会话排除（无工具执行语义，"已完成"指文档解读属合法）；额度用尽则放行（不阻断）。
        boolean completionClaim = fabricationGuard.isCompletionClaimWithoutToolAction(responseBuilder.toString());
        boolean blankAnswer = fabricationGuard.isBlankVisibleAnswer(responseBuilder.toString());
        boolean thinkingUnclosed = fabricationGuard.isThinkingUnclosed(responseBuilder.toString());
        if (fabricationGuard.isEnabled() && watch != null && !watch.isRagInjected()
                && toolCalls.isEmpty()
                && fabricationGuard.hasCorrectionBudget(watch)
                && (completionClaim || blankAnswer || thinkingUnclosed)) {
            log.warn("Completion claim without tool action, correcting: sessionId={}, turnId={}", sessionId, turnId);
            watch.getCorrectionCount().incrementAndGet();
            // 拦截内容不下发 SSE、不进正文（用户无需感知，工程纠偏即可）
            watch.setRetryStartOffset(responseBuilder.length());
            // detail 记录命中信号组合，供回归观测区分事故形态
            String hitSignals = (completionClaim ? "completion_claim " : "")
                + (blankAnswer ? "blank_visible " : "")
                + (thinkingUnclosed ? "thinking_unclosed" : "");
            sessionEventService.logFabricationGuard(sessionId, turnId, userId, "completion_claim_intercepted_retry",
                null, "0 tool calls, answer signals: " + hitSignals.trim() + ", correcting with hint",
                finishReason);
            // 收尾纠偏重试：本轮尚未落库/落 turn_finished，由重跑后的收尾统一落
            attemptStream(1, useFallback, retryModel, thinking, prepared, responseBuilder,
                sessionId, turnId, userId, startedAt, sink, upstreamRef,
                fabricationGuard.buildCompletionClaimCorrectionHint(), timeline, watch);
            return;
        }

        // P1-E 工具真实返回摘要入历史：落 content.digest 独立字段（模型专用，前端不渲染），
        // 不再拼进正文/时间线——上一版拼进正文导致用户在回答结尾看到"【系统注：…】"。
        // 下一轮构建 LLM 上下文时由 ChatRuntimeExecutor 拼接到 assistant 消息尾部，模型仍可见。
        String digestText = fabricationGuard.buildToolCallDigestText(toolCalls);

        if (!responseBuilder.isEmpty() || !toolCalls.isEmpty()) {
            chatHistoryService.saveAssistantMessage(
                sessionId,
                userId,
                responseBuilder.toString(),
                toolCalls,
                model,
                trace.total(),
                chatRuntimeExecutor.toMetadataJson(metrics),
                timeline.build(),
                digestText
            );
        }
        // 事件 content 同步用不含 digest 的用户可见正文（工具明细已在 tool_call_records 里，工程观测不缺）
        sessionEventService.logAssistantMessage(
            sessionId,
            turnId,
            userId,
            responseBuilder.toString(),
            toolCalls,
            metrics
        );
        sessionEventService.logTurnFinished(sessionId, turnId, userId, "success", metrics, null);

        sink.tryEmitNext("[DONE]");
        sink.tryEmitComplete();
    }

    private void handleError(PreparedChatRuntime prepared,
                             StringBuilder responseBuilder,
                             String sessionId,
                             String turnId,
                             Integer userId,
                             long startedAt,
                             Throwable error,
                             Sinks.Many<String> sink,
                             String model,
                             boolean thinking,
                             org.springframework.ai.chat.model.ChatResponse lastResponse,
                             String finishReasonOverride,
                             TurnTimelineBuilder timeline) {
        List<ToolCallRecord> toolCalls = chatRuntimeExecutor.collectToolCallRecords(prepared.wrappedTools());
        ModelTraceInfo trace = extractModelTrace(lastResponse);
        // 帧级采集值优先：lastResponse 可能是 usage-only 帧（无 finish_reason），此时用流中最后一次非空值兜底
        String finishReason = finishReasonOverride != null ? finishReasonOverride : trace.reason();
        ChatExecutionMetrics metrics = chatRuntimeExecutor.buildMetrics(
            prepared.preset().name(),
            startedAt,
            toolCalls.size(),
            model,
            thinking,
            finishReason,
            trace.prompt(),
            trace.completion(),
            trace.total()
        );
        sessionEventService.logTurnFinished(sessionId, turnId, userId, "error", metrics, error.getMessage());
        activeGenerations.remove(sessionId);

        // 兜底落库:生成失败时已产出的部分内容保留入库,避免长回合回答全部丢失
        if (!responseBuilder.isEmpty() || !toolCalls.isEmpty()) {
            String partialText = responseBuilder.isEmpty()
                ? ""
                : responseBuilder + "\n\n> ⚠️ 本次回答生成失败被截断，以上为已生成部分。\n";
            // 截断提示同样只落库不走 SSE，同步进时间线保持落库一致
            if (!responseBuilder.isEmpty()) {
                timeline.appendText("\n\n> ⚠️ 本次回答生成失败被截断，以上为已生成部分。\n");
            }
            chatHistoryService.saveAssistantMessage(
                sessionId, userId, partialText, toolCalls, model, trace.total(),
                chatRuntimeExecutor.toMetadataJson(metrics), timeline.build()
            );
        }

        // 关键：先发送 error:{json} 文本事件，再 complete
        // 之前直接 tryEmitError，前端只能看到 SSE 连接断开，无法拿到错误信息
        String errorMsg = error.getMessage() != null ? error.getMessage() : error.getClass().getSimpleName();
        String errorEvent = buildErrorEvent("stream_error", errorMsg);
        sink.tryEmitNext("error:" + errorEvent);
        sink.tryEmitNext("[DONE]");
        sink.tryEmitComplete();
    }

    /**
     * 结论收敛兜底：发生过工具调用但正文缺少明确结论时，追加一段说明。
     *
     * <p>仅在"正文整段像思考性独白(没有给出结果性内容)"时兜底：
     * 已含结论小节、或正文包含实质性作答(以句号/问号/表格节点正常收尾)均不追加，
     * 避免误伤正常回答。深度思考模式下模型常在工具往返后把正文留在思考态，这里兜底提示。</p>
     */
    static void appendConclusionFallback(StringBuilder response, List<ToolCallRecord> toolCalls) {
        if (toolCalls.isEmpty() || response.isEmpty()) {
            return;
        }
        String text = response.toString();
        // 已有关键结论小节：不再追加
        if (text.contains("## 结论") || text.contains("结论：") || text.contains("结论:")
                || text.contains("【结论】")) {
            return;
        }
        // 正文已含实质性产出（图表/小节标题/GFM 表格）视为已收敛：
        // 五节以上的完整报告即使没有"结论"字样也不应误加提示
        if (text.contains("```echarts") || text.contains("\n## ") || text.contains("\n|")) {
            return;
        }
        // 仅当结尾窗口（最后 200 字符）呈现"思考性收尾"特征时才兜底。
        // 旧实现用 (?s) 对全文匹配，等价于"全文任意位置出现过思考词"，长报告极易误伤
        String tail = text.trim();
        String window = tail.length() > 200 ? tail.substring(tail.length() - 200) : tail;
        boolean thinkingEnd = !window.endsWith("。") && !window.endsWith(".")
            && !window.endsWith("？") && !window.endsWith("!") && !window.endsWith("！")
            && window.matches(
                "(?s).*(让我|我需|我先|我在|我决定|我给出|我接下来|总结|核实|确认|再确认|换个思路|重新试|需要再).*");
        if (thinkingEnd) {
            response.append("\n\n> 已尝试查询相关数据并完成工具调用，但本次未在正文给出明确结论。"
                + "如需更精确结果，可调整时间范围或查询条件后重试。\n");
        }
    }

    /**
     * 用户主动停止一轮生成（前端"停止"按钮）。
     *
     * <p>与客户端意外断开的语义区分:意外断开(切菜单/刷新/网络中断)不再终止生成,
     * 仅显式调用本方法才终止。终止时已生成的半成品内容落库保留,
     * 事件表记录 turn_finished(cancelled, user_stopped)。</p>
     *
     * @param sessionId 目标会话 id
     * @return true=找到并终止了进行中的生成;false=该会话当前没有进行中的生成(或非本人发起)
     */
    public boolean stopGeneration(String sessionId) {
        ActiveGeneration generation = activeGenerations.remove(sessionId);
        if (generation == null) {
            return false;
        }
        // 归属校验:仅发起人本人可停止
        Integer currentUserId = currentUserService.getCurrentUserId();
        if (generation.userId() != null && currentUserId != null
                && !generation.userId().equals(currentUserId)) {
            log.warn("Stop generation denied: session not owned by current user, sessionId={}", sessionId);
            return false;
        }
        if (!generation.upstream().isDisposed()) {
            generation.upstream().dispose();
        }
        // 整轮停止联动：把该会话全部运行中的子 agent 一并标记停止，
        // 子 agent 在下一个工具调用边界自检命中后收尾，避免上游停了子 agent 还空跑
        subagentControlService.stopAll(sessionId);

        List<ToolCallRecord> toolCalls = chatRuntimeExecutor.collectToolCallRecords(generation.prepared().wrappedTools());
        String partialText = generation.responseBuilder().toString();
        if (!partialText.isEmpty() || !toolCalls.isEmpty()) {
            String stopNotice = "\n\n> ⚠️ 已手动停止生成，以上为已生成部分。\n";
            if (!partialText.isEmpty()) {
                partialText = partialText + stopNotice;
                // 停止提示只落库不走 SSE，同步进时间线保持落库一致
                generation.timeline().appendText(stopNotice);
            }
            chatHistoryService.saveAssistantMessage(
                sessionId, generation.userId(), partialText, toolCalls, generation.model(), null, null,
                generation.timeline().build()
            );
        }
        sessionEventService.logTurnFinished(
            sessionId, generation.turnId(), generation.userId(), "cancelled", null, "user_stopped");
        // 显式停止事件：之前只 complete 不发事件，前端表现为"回答戛然而止"静默断流，
        // 无法区分正常结束与用户停止（2026-10-21 事故轮次 b3646c33 即此表现）。
        // 先发 stop:{json} 再 [DONE]/complete，与 error 路径协议对齐，前端据此展示"已停止"状态
        try {
            var stopNode = ERROR_MAPPER.createObjectNode();
            stopNode.put("type", "user_stopped");
            stopNode.put("message", "已手动停止生成");
            generation.sink().tryEmitNext("stop:" + stopNode);
        } catch (Exception ignored) {
            // 事件发送失败不影响停止主流程
        }
        generation.sink().tryEmitNext("[DONE]");
        generation.sink().tryEmitComplete();
        log.info("Generation stopped by user: sessionId={}, turnId={}", sessionId, generation.turnId());
        return true;
    }

    /**
     * 精准停止单个子 agent（前端子 agent 卡片上的「终止」按钮）。
     *
     * <p>标记式停止：子 agent 在下一个工具调用边界自检命中后收尾并回传"已被用户终止"。
     * 同时向当前轮的 SSE 流发送 agent 终止事件，让前端卡片立即切到已终止态。
     * 会话当前没有进行中的生成时仍可标记（子 agent 可能还在后台跑完收尾），
     * 但不发事件（流已关闭）。</p>
     *
     * @param sessionId 会话 id
     * @param agentId   子 agent id（agent: 事件中的 agent_id）
     * @return true=标记成功;false=该子 agent 已不在运行
     */
    public boolean stopSubagent(String sessionId, String agentId) {
        boolean stopped = subagentControlService.stopAgent(sessionId, agentId);
        if (!stopped) {
            log.info("Stop subagent skipped (not running): sessionId={}, agentId={}", sessionId, agentId);
            return false;
        }
        ActiveGeneration generation = activeGenerations.get(sessionId);
        if (generation != null) {
            try {
                var node = ERROR_MAPPER.createObjectNode();
                node.put("event", "finish");
                node.put("agent_id", agentId);
                node.put("agent_name", agentId);
                node.put("status", "stopped");
                node.put("summary", "该子任务已被用户手动终止");
                generation.sink().tryEmitNext("agent:" + node.toString());
            } catch (Exception ignored) {
                // 事件发送失败不影响停止语义
            }
        }
        log.info("Subagent stopped by user: sessionId={}, agentId={}", sessionId, agentId);
        return true;
    }

    private String buildErrorEvent(String errorCode, String errorMessage) {
        try {
            var node = ERROR_MAPPER.createObjectNode();
            node.put("error_code", errorCode);
            node.put("error_message", errorMessage);
            return node.toString();
        } catch (Exception ignored) {
            // 序列化 error event 失败,降级为字符串拼接,不影响主流程
            log.warn("serialize error event failed,不影响主流程", ignored);
            return "{\"error_code\":\"" + errorCode + "\",\"error_message\":\"" + errorMessage + "\"}";
        }
    }

    private String resolveSessionId(String conversationId) {
        if (conversationId != null && !conversationId.isBlank()) {
            return conversationId;
        }
        return UUID.randomUUID().toString();
    }

    /**
     * 选择运行时预设。
     *
     * <p>选择优先级：
     * <ol>
     *   <li>前端显式指定 preset → 直接用</li>
     *   <li>深度思考开关开启（thinking=true）→ deep-research
     *       （研究工具：联网搜索 + 数据库直查 + 研究方法论提示）</li>
     *   <li>有 kbIds → rag-debug（自动推断，方便排查 RAG 召回问题）</li>
     *   <li>其它 → chat-standard</li>
     * </ol>
     */
    private com.aitdc.runtime.chat.ChatRuntimePreset resolvePreset(ChatRequest request) {
        if (request.preset() != null && !request.preset().isBlank()) {
            return com.aitdc.runtime.chat.ChatRuntimePreset.of(request.preset());
        }
        // 深度思考是"特性开关"：挂载联网搜索/数据库直查研究工具，与 RAG（kbIds）不冲突
        if (Boolean.TRUE.equals(request.thinking())) {
            return com.aitdc.runtime.chat.ChatRuntimePreset.deepResearch();
        }
        if (request.kbIds() != null && !request.kbIds().isEmpty()) {
            return com.aitdc.runtime.chat.ChatRuntimePreset.ragDebug();
        }
        return com.aitdc.runtime.chat.ChatRuntimePreset.standard();
    }

    /**
     * 解析当前用户的邮箱：优先用 SecurityContext 中的，缺失则从 Redis 反查 token→email。
     * 解析出的邮箱会随 ChatExecutionRequest 流入 Reactor 链路，供工具调用时使用。
     */
    private String resolveUserEmailForRequest(String userEmail, String token) {
        String resolved = resolveUserEmail(userEmail, token);
        if (resolved != null) {
            log.info("User email for tool calls: {}", resolved);
        }
        return resolved;
    }

    private String resolveUserEmail(String userEmail, String token) {
        if (userEmail != null) {
            return userEmail;
        }
        if (token == null) {
            return null;
        }
        try {
            return redisTemplate.opsForValue().get(TOKEN_EMAIL_KEY_PREFIX + token);
        } catch (Exception error) {
            log.warn("Query user email from Redis failed: {}", error.getMessage());
            return null;
        }
    }

    private String extractToken(String authHeader) {
        if (authHeader == null || authHeader.isBlank()) {
            return null;
        }
        if (authHeader.startsWith("Bearer ")) {
            return authHeader.substring(7).trim();
        }
        return authHeader.trim();
    }

    private String truncateForLog(String message) {
        if (message == null) return null;
        return message.length() > 50 ? message.substring(0, 50) + "..." : message;
    }

    /**
     * 流中附件链接缓冲器：markdown 链接可能跨 chunk 到达（如 "[文件名](/ai-tdc/chat/att" + "achments/1/download)"），
     * 逐帧正则替换会漏。原理：检测"未闭合的 [ 或 ](...未闭合的链接中间态"延迟下发；
     * 链接闭合后若是附件下载链接则替换为纯文本文件名再下发，普通链接/普通方括号文本原样放行。
     * 缓冲遇到换行或超过上限时原样放行（markdown 链接不跨行，防孤立 [ 卡住尾部内容）。
     * 包级可见：供单测直接验证跨 chunk 行为。
     */
    static final class AttachmentLinkStreamSanitizer {

        /** 缓冲上限：超过即认为不是链接形态，原样放行 */
        static final int MAX_PENDING = 500;

        private final StringBuilder pending = new StringBuilder();

        /** 处理一个 chunk，返回本次可安全下发的文本（可能为空串） */
        String offer(String chunk) {
            pending.append(chunk);
            StringBuilder out = new StringBuilder();
            while (true) {
                String text = pending.toString();

                // 先替换已完整闭合的附件下载链接，剩余部分继续扫描
                java.util.regex.Matcher closed =
                    ChatHistoryService.ATTACHMENT_MD_LINK_PATTERN.matcher(text);
                if (closed.find()) {
                    out.append(text, 0, closed.start()).append(closed.group(1));
                    pending.setLength(0);
                    pending.append(text.substring(closed.end()));
                    continue;
                }

                // 找最后一个未决的 '[' 判断是否处于潜在链接中间态
                int bracket = text.lastIndexOf('[');
                if (bracket < 0) {
                    out.append(text);
                    pending.setLength(0);
                    break;
                }
                String tail = text.substring(bracket);

                // 放行条件：换行（链接不跨行）/ 超上限 / ']' 已闭合且其后不是 '('（普通方括号文本）
                // / 链接括号已整体闭合但不是附件路径（普通链接原样透传）
                if (tail.contains("\n") || tail.length() > MAX_PENDING) {
                    out.append(text);
                    pending.setLength(0);
                    break;
                }
                int close = tail.indexOf(']');
                if (close >= 0) {
                    String after = tail.substring(close + 1);
                    if (!after.startsWith("(") || after.contains(")")) {
                        out.append(text);
                        pending.setLength(0);
                        break;
                    }
                }

                // 确实处于链接中间态：'[' 之前的安全部分立即下发，'[' 起留待下一帧
                out.append(text, 0, bracket);
                pending.setLength(0);
                pending.append(tail);
                break;
            }
            return out.toString();
        }

        /** 流结束时冲洗缓冲：闭合的附件链接先替换，残缺的中间态原样下发（渲染为普通文本不可点击） */
        String flush() {
            String rest = ChatHistoryService.stripAttachmentLinks(pending.toString());
            pending.setLength(0);
            return rest;
        }
    }
}
