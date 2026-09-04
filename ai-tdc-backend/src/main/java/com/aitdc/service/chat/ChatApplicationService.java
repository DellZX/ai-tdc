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
    /** DeepSeek 模型失败时的降级兜底默认模型（V4 最新）。
     *  注意：深度思考（thinking）不是独立模型，通过请求里的 thinking 参数控制（见 attemptStream），
     *  旧的 deepseek-chat / deepseek-reasoner 已于 2026-07-24 官方停用。 */
    private static final String DEEPSEEK_CHAT = "deepseek-v4-flash";
    private static final com.fasterxml.jackson.databind.ObjectMapper ERROR_MAPPER = new com.fasterxml.jackson.databind.ObjectMapper();

    private final ChatClient chatClient;
    /** 备用模型客户端（DeepSeek）：主模型失败时自动降级 / 深度思考模式使用 */
    private final ChatClient fallbackChatClient;
    private final ChatHistoryService chatHistoryService;
    private final ChatRuntimeExecutor chatRuntimeExecutor;
    private final ChatUserMessageService chatUserMessageService;
    private final StringRedisTemplate redisTemplate;
    private final CurrentUserService currentUserService;
    private final SessionEventService sessionEventService;
    private final com.aitdc.runtime.chat.ChatHistoryCompactor chatHistoryCompactor;
    private final com.aitdc.runtime.workflow.WorkflowRuntimeExecutor workflowRuntimeExecutor;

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
                                  com.aitdc.runtime.workflow.WorkflowRuntimeExecutor workflowRuntimeExecutor) {
        this.chatClient = chatClient;
        this.fallbackChatClient = fallbackChatClient;
        this.chatHistoryService = chatHistoryService;
        this.chatRuntimeExecutor = chatRuntimeExecutor;
        this.chatUserMessageService = chatUserMessageService;
        this.redisTemplate = redisTemplate;
        this.currentUserService = currentUserService;
        this.sessionEventService = sessionEventService;
        this.chatHistoryCompactor = chatHistoryCompactor;
        this.workflowRuntimeExecutor = workflowRuntimeExecutor;
    }

    public Flux<String> send(ChatRequest request, String authHeader) {
        log.info("ChatApplicationService.send() entered: message={}, conversationId={}",
            truncateForLog(request.message()),
            request.conversationId());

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

        try {
            // 阶段2: 选择预设; 工作流预设走 WorkflowRuntimeExecutor, 不走单 turn ChatClient 链路
            com.aitdc.runtime.chat.ChatRuntimePreset preset = resolvePreset(request);
            if (preset.workflowType() != null) {
                return runWorkflowPreset(request, sessionId, turnId, userId, preset);
            }

            // 阶段3: 加载历史并压缩; 准备用户消息(RAG 检索); 写事件流
            com.aitdc.runtime.chat.CompactionResult compaction =
                loadHistoryAndCompact(sessionId, turnId, userId, preset);
            PreparedUserMessage preparedMsg = prepareUserMessage(request, preset);
            if (preset.enableHistory()) {
                chatHistoryService.saveUserMessage(sessionId, userId, preparedMsg.content());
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
            return subscribeStream(
                prepared, responseBuilder, sessionId, turnId, userId, startedAt, sink,
                request.model(), Boolean.TRUE.equals(request.thinking()));
        } catch (RuntimeException error) {
            return Flux.error(error);
        }
    }

    /**
     * 加载历史并按需压缩。
     *
     * <p>开启历史时取最近 HISTORY_LIMIT 条;长会话超阈值时把前 N 条压成摘要、
     * 保留最近 K 条原文。禁用历史的预设(eval-replay)不压缩,保证同输入同输出。
     */
    private com.aitdc.runtime.chat.CompactionResult loadHistoryAndCompact(
            String sessionId, String turnId, Integer userId,
            com.aitdc.runtime.chat.ChatRuntimePreset preset) {
        List<ChatHistory> rawHistory = preset.enableHistory()
            ? chatHistoryService.getHistoryByUser(sessionId, userId, HISTORY_LIMIT)
            : java.util.Collections.emptyList();
        return preset.enableHistory()
            ? chatHistoryCompactor.compactIfNeeded(sessionId, rawHistory, userId, turnId)
            : com.aitdc.runtime.chat.CompactionResult.notCompacted(rawHistory);
    }

    /**
     * 准备用户消息: 走 RAG 预设时检索知识库, 否则构造空检索结果。
     *
     * <p>preset.enableRag=false 时不检索; kbIds 为空时也不检索。
     */
    private PreparedUserMessage prepareUserMessage(ChatRequest request,
                                                  com.aitdc.runtime.chat.ChatRuntimePreset preset) {
        boolean doRag = preset.enableRag() && request.kbIds() != null && !request.kbIds().isEmpty();
        return doRag
            ? chatUserMessageService.prepare(request.message(), request.kbIds())
            : new PreparedUserMessage(request.message(), com.aitdc.rag.RagRetrievalResult.empty());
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
            resolveSkillMention(request)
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
     *   <li>用户手动选择 DeepSeek 系模型 → 备用客户端 + 该模型，失败自动退到默认 DeepSeek 模型</li>
     *   <li>用户选择 MiniMax 系模型 → 主客户端，失败自动降级到默认 DeepSeek 模型重发</li>
     * </ul>
     *
     * <p>“深度思考”（thinking）是与模型解耦的开关，通过 DeepSeek 请求的 thinking 参数（enabled/disabled）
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
                                         boolean thinking) {
        boolean deepSeekOverride = modelOverride != null
            && modelOverride.toLowerCase().startsWith("deepseek");

        java.util.concurrent.atomic.AtomicReference<reactor.core.Disposable> upstreamRef =
            new java.util.concurrent.atomic.AtomicReference<>();

        // 深度思考通过 thinking 参数控制，不再强制切到某个"推理模型"；
        // 路由只看用户选的模型属于哪个客户端（deepseek 开头 → 备用客户端，其余 → 主客户端）
        boolean firstUseFallback = deepSeekOverride;
        String firstModel = modelOverride;

        attemptStream(0, firstUseFallback, firstModel, thinking, prepared, responseBuilder,
            sessionId, turnId, userId, startedAt, sink, upstreamRef);

        return sink.asFlux().doOnCancel(() -> {
            log.info("Client disconnected, cancelling upstream ChatClient stream: sessionId={}, turnId={}",
                sessionId, turnId);
            reactor.core.Disposable upstream = upstreamRef.get();
            if (upstream != null && !upstream.isDisposed()) {
                upstream.dispose();
            }
            handleClientDisconnect(prepared, sessionId, turnId, userId, startedAt);
        });
    }

    /**
     * 发起一次流式调用尝试。
     *
     * @param attemptNo 尝试序号（0 起）；失败时若 attemptNo=0 统一降级到默认 DeepSeek 模型再试一次
     * @param useFallback true=备用客户端（DeepSeek），false=主客户端（MiniMax）
     * @param model      模型名；null 表示用客户端默认模型
     * @param thinking   深度思考开关：true=enabled，false=disabled。仅对 DeepSeek 请求注入 thinking 参数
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
                               java.util.concurrent.atomic.AtomicReference<reactor.core.Disposable> upstreamRef) {
        ChatClient client = useFallback ? fallbackChatClient : chatClient;
        var promptSpec = client.prompt().messages(prepared.messages());
        applyModelOptions(promptSpec, useFallback, model, thinking);
        if (!prepared.wrappedTools().isEmpty()) {
            promptSpec.tools(prepared.wrappedTools().toArray());
        }

        reactor.core.Disposable upstream = promptSpec.stream().content()
            .doOnNext(chunk -> {
                responseBuilder.append(chunk);
                if (chunk != null && !chunk.isEmpty()) {
                    sink.tryEmitNext(chunk);
                }
            })
            .doOnComplete(() -> handleCompletion(
                prepared, responseBuilder, sessionId, turnId, userId, startedAt, sink
            ))
            .doOnError(error -> {
                // 首次失败 → 统一降级到默认 DeepSeek 模型重发（用户无感知）
                if (attemptNo == 0) {
                    log.warn("Model call failed, degrading to default DeepSeek model: sessionId={}, turnId={}, error={}",
                        sessionId, turnId, error.getMessage());
                    if (!useFallback) {
                        String notice = "\n\n> ⚠️ 主模型调用失败，已自动切换备用模型重新回答…\n\n";
                        responseBuilder.append(notice);
                        sink.tryEmitNext(notice);
                    }
                    attemptStream(1, true, DEEPSEEK_CHAT, thinking, prepared, responseBuilder,
                        sessionId, turnId, userId, startedAt, sink, upstreamRef);
                    return;
                }
                handleError(prepared, sessionId, turnId, userId, startedAt, error, sink);
            })
            .subscribe();
        upstreamRef.set(upstream);
    }

    /**
     * 把模型名与深度思考开关落到 ChatClient 的请求 options 上。
     *
     * <p>DeepSeek（备用客户端）通过 openai-java SDK 的 extraBody 注入 thinking 参数
     * （官方认 thinking={"type":"enabled/disabled"}），与模型选择解耦；
     * MiniMax（主客户端）不支持该参数，仅设置模型名。
     */
    private static void applyModelOptions(
            org.springframework.ai.chat.client.ChatClient.ChatClientRequestSpec promptSpec,
            boolean useFallback, String model, boolean thinking) {
        if (useFallback) {
            org.springframework.ai.openai.OpenAiChatOptions.Builder builder =
                org.springframework.ai.openai.OpenAiChatOptions.builder();
            if (model != null && !model.isBlank()) {
                builder.model(model);
            }
            // deepseek-v4 的思考模式就是 thinking 参数开关，无需切换模型
            builder.extraBody(java.util.Map.of("thinking",
                java.util.Map.of("type", thinking ? "enabled" : "disabled")));
            // Spring AI 2.0 的 options(...) 泛型要求 ChatOptions.Builder<?>，直接传 builder 而非 builder.build()
            promptSpec.options(builder);
        } else if (model != null && !model.isBlank()) {
            promptSpec.options(
                org.springframework.ai.chat.prompt.ChatOptions.builder().model(model));
        }
    }

    public List<ChatHistory> history(String sessionId, Integer limit) {
        return chatHistoryService.getHistoryByUser(sessionId, currentUserService.getCurrentUserId(), limit);
    }

    public List<ChatHistory> sessions(Integer limit) {
        return chatHistoryService.listUserSessions(currentUserService.getCurrentUserId(), limit);
    }

    /**
     * 工作流分析预设：调 WorkflowRuntimeExecutor 跑多 Agent 图，
     * 把结果文本一次性推给前端 sink，复用主链路的事件流与历史落库。
     *
     * <p>与单 turn 聊天的差异：
     * <ul>
     *   <li>不挂聊天工具、不走 RAG、不压缩历史</li>
     *   <li>工作流节点内部的 ChatClient 调用是同步的，整段文本一次性推送</li>
     *   <li>事件流仍写 turn_started/message_user/step_started/assistant_message/turn_finished</li>
     * </ul>
     */
    private Flux<String> runWorkflowPreset(ChatRequest request, String sessionId, String turnId,
                                           Integer userId, com.aitdc.runtime.chat.ChatRuntimePreset preset) {
        Sinks.Many<String> sink = Sinks.many().multicast().onBackpressureBuffer();
        sessionEventService.logUserMessage(sessionId, turnId, userId, request.message(), request.kbIds());
        chatHistoryService.saveUserMessage(sessionId, userId, request.message());

        try {
            com.aitdc.runtime.workflow.WorkflowRuntimeExecutor.WorkflowExecutionResult result =
                workflowRuntimeExecutor.execute(sessionId, turnId, userId, request.message(), preset);
            String sseText = result.sseText();

            if (!sseText.isEmpty()) {
                chatHistoryService.saveAssistantMessage(
                    sessionId, userId, sseText, List.of(), "workflow",
                    null, chatRuntimeExecutor.toMetadataJson(result.metrics())
                );
            }
            sessionEventService.logAssistantMessage(
                sessionId, turnId, userId, sseText, List.of(), result.metrics()
            );
            sessionEventService.logTurnFinished(
                sessionId, turnId, userId,
                result.errorMessage() == null ? "success" : "error",
                result.metrics(), result.errorMessage()
            );

            sink.tryEmitNext(sseText);
            sink.tryEmitNext("[DONE]");
            sink.tryEmitComplete();
        } catch (RuntimeException error) {
            sessionEventService.logTurnFinished(
                sessionId, turnId, userId, "error", null, error.getMessage()
            );
            sink.tryEmitNext("error:" + buildErrorEvent("workflow_error", error.getMessage()));
            sink.tryEmitNext("[DONE]");
            sink.tryEmitComplete();
        }
        return sink.asFlux();
    }

    public void clearSession(String sessionId) {
        chatHistoryService.clearHistoryByUser(sessionId, currentUserService.getCurrentUserId());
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
     * 当前不做用户级权限过滤（事件表 user_id 字段已记录，前端调试页可自行过滤）。</p>
     */
    public List<com.aitdc.model.AgentSessionEvent> trace(String sessionId, int limit) {
        return sessionEventService.listBySessionId(sessionId, limit);
    }

    private void handleCompletion(PreparedChatRuntime prepared,
                                  StringBuilder responseBuilder,
                                  String sessionId,
                                  String turnId,
                                  Integer userId,
                                  long startedAt,
                                  Sinks.Many<String> sink) {
        List<ToolCallRecord> toolCalls = chatRuntimeExecutor.collectToolCallRecords(prepared.wrappedTools());
        ChatExecutionMetrics metrics = chatRuntimeExecutor.buildMetrics(
            prepared.preset().name(),
            startedAt,
            toolCalls.size()
        );

        if (!responseBuilder.isEmpty() || !toolCalls.isEmpty()) {
            chatHistoryService.saveAssistantMessage(
                sessionId,
                userId,
                responseBuilder.toString(),
                toolCalls,
                "spring-ai",
                null,
                chatRuntimeExecutor.toMetadataJson(metrics)
            );
        }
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
                             String sessionId,
                             String turnId,
                             Integer userId,
                             long startedAt,
                             Throwable error,
                             Sinks.Many<String> sink) {
        List<ToolCallRecord> toolCalls = chatRuntimeExecutor.collectToolCallRecords(prepared.wrappedTools());
        ChatExecutionMetrics metrics = chatRuntimeExecutor.buildMetrics(
            prepared.preset().name(),
            startedAt,
            toolCalls.size()
        );
        sessionEventService.logTurnFinished(sessionId, turnId, userId, "error", metrics, error.getMessage());
        // 关键：先发送 error:{json} 文本事件，再 complete
        // 之前直接 tryEmitError，前端只能看到 SSE 连接断开，无法拿到错误信息
        String errorMsg = error.getMessage() != null ? error.getMessage() : error.getClass().getSimpleName();
        String errorEvent = buildErrorEvent("stream_error", errorMsg);
        sink.tryEmitNext("error:" + errorEvent);
        sink.tryEmitNext("[DONE]");
        sink.tryEmitComplete();
    }

    /**
     * 客户端断开处理：记录事件流为 cancelled 状态，避免事件表里 turn 永远停在 started。
     */
    private void handleClientDisconnect(PreparedChatRuntime prepared,
                                        String sessionId,
                                        String turnId,
                                        Integer userId,
                                        long startedAt) {
        List<ToolCallRecord> toolCalls = chatRuntimeExecutor.collectToolCallRecords(prepared.wrappedTools());
        ChatExecutionMetrics metrics = chatRuntimeExecutor.buildMetrics(
            prepared.preset().name(),
            startedAt,
            toolCalls.size()
        );
        sessionEventService.logTurnFinished(
            sessionId, turnId, userId, "cancelled", metrics, "client_disconnected"
        );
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
     *   <li>有 kbIds → rag-debug（自动推断，方便排查 RAG 召回问题）</li>
     *   <li>其它 → chat-standard</li>
     * </ol>
     */
    private com.aitdc.runtime.chat.ChatRuntimePreset resolvePreset(ChatRequest request) {
        if (request.preset() != null && !request.preset().isBlank()) {
            return com.aitdc.runtime.chat.ChatRuntimePreset.of(request.preset());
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
}
