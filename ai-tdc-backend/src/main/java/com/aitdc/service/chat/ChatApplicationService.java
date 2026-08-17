package com.aitdc.service.chat;

import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.security.core.context.SecurityContextHolder;

import com.aitdc.context.AuthContextHolder;
import com.aitdc.controller.chat.ChatRequest;
import com.aitdc.controller.chat.support.ToolCallbackEventWrapper;
import com.aitdc.model.BackendUser;
import com.aitdc.model.ChatHistory;
import com.aitdc.model.ToolCallRecord;
import com.aitdc.runtime.chat.ChatExecutionMetrics;
import com.aitdc.runtime.chat.ChatExecutionRequest;
import com.aitdc.runtime.chat.ChatRuntimeExecutor;
import com.aitdc.runtime.chat.ChatUserMessageService;
import com.aitdc.runtime.chat.PreparedChatRuntime;
import com.aitdc.service.permission.CurrentUserService;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

@Service
public class ChatApplicationService {

    private static final Logger log = LoggerFactory.getLogger(ChatApplicationService.class);
    private static final String TOKEN_EMAIL_KEY_PREFIX = "ai-tdc:token-email:";
    private static final int HISTORY_LIMIT = 20;

    private final ChatClient chatClient;
    private final ChatHistoryService chatHistoryService;
    private final ChatRuntimeExecutor chatRuntimeExecutor;
    private final ChatUserMessageService chatUserMessageService;
    private final StringRedisTemplate redisTemplate;
    private final CurrentUserService currentUserService;
    private final SessionEventService sessionEventService;

    public ChatApplicationService(ChatClient chatClient,
                                  ChatHistoryService chatHistoryService,
                                  ChatRuntimeExecutor chatRuntimeExecutor,
                                  ChatUserMessageService chatUserMessageService,
                                  StringRedisTemplate redisTemplate,
                                  CurrentUserService currentUserService,
                                  SessionEventService sessionEventService) {
        this.chatClient = chatClient;
        this.chatHistoryService = chatHistoryService;
        this.chatRuntimeExecutor = chatRuntimeExecutor;
        this.chatUserMessageService = chatUserMessageService;
        this.redisTemplate = redisTemplate;
        this.currentUserService = currentUserService;
        this.sessionEventService = sessionEventService;
    }

    public Flux<String> send(ChatRequest request, String authHeader) {
        log.info("ChatApplicationService.send() entered: message={}, conversationId={}",
            request.message() == null
                ? null
                : (request.message().length() > 50
                    ? request.message().substring(0, 50) + "..."
                    : request.message()),
            request.conversationId());

        String sessionId = resolveSessionId(request.conversationId());
        String turnId = UUID.randomUUID().toString();
        BackendUser currentUser = currentUserService.getCurrentUser();
        Integer userId = currentUser == null ? null : currentUser.getId();
        String userEmail = currentUser == null ? null : currentUser.getUsername();
        String token = extractToken(authHeader);

        populateAuthContext(userId, token, userEmail);
        sessionEventService.logTurnStarted(sessionId, turnId, userId, request.message(), request.kbIds());
        sessionEventService.logRequestHeader(sessionId, turnId, userId, userEmail, token != null);

        Sinks.Many<String> sink = Sinks.many().multicast().onBackpressureBuffer();
        StringBuilder responseBuilder = new StringBuilder();

        try {
            List<ChatHistory> history = chatHistoryService.getHistoryByUser(sessionId, userId, HISTORY_LIMIT);
            String userMessage = chatUserMessageService.buildUserMessage(request.message(), request.kbIds());
            chatHistoryService.saveUserMessage(sessionId, userId, userMessage);
            sessionEventService.logUserMessage(sessionId, turnId, userId, request.message(), request.kbIds());

            ChatExecutionRequest executionRequest = new ChatExecutionRequest(
                sessionId,
                turnId,
                userMessage,
                history,
                userId,
                userEmail,
                token,
                SecurityContextHolder.getContext().getAuthentication()
            );
            PreparedChatRuntime prepared = chatRuntimeExecutor.prepare(executionRequest, sink);
            long startedAt = System.currentTimeMillis();
            sessionEventService.logStepStarted(
                sessionId,
                turnId,
                userId,
                prepared.preset().name(),
                history.size(),
                prepared.wrappedTools().size()
            );

            var promptSpec = chatClient.prompt().messages(prepared.messages());
            if (!prepared.wrappedTools().isEmpty()) {
                Object[] toolArguments = prepared.wrappedTools().toArray();
                promptSpec.tools(toolArguments);
            }

            promptSpec.stream().content()
                .doOnNext(chunk -> {
                    responseBuilder.append(chunk);
                    if (chunk != null && !chunk.isEmpty()) {
                        sink.tryEmitNext(chunk);
                    }
                })
                .doOnComplete(() -> handleCompletion(
                    prepared,
                    responseBuilder,
                    sessionId,
                    turnId,
                    userId,
                    startedAt,
                    sink
                ))
                .doOnError(error -> handleError(prepared, sessionId, turnId, userId, startedAt, error, sink))
                .subscribe();

            return sink.asFlux();
        } catch (RuntimeException error) {
            AuthContextHolder.clear();
            return Flux.error(error);
        }
    }

    public List<ChatHistory> history(String sessionId, Integer limit) {
        return chatHistoryService.getHistoryByUser(sessionId, currentUserService.getCurrentUserId(), limit);
    }

    public List<ChatHistory> sessions(Integer limit) {
        return chatHistoryService.listUserSessions(currentUserService.getCurrentUserId(), limit);
    }

    public void clearSession(String sessionId) {
        chatHistoryService.clearHistoryByUser(sessionId, currentUserService.getCurrentUserId());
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
        AuthContextHolder.clear();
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
        AuthContextHolder.clear();
        sink.tryEmitError(error);
    }

    private String resolveSessionId(String conversationId) {
        if (conversationId != null && !conversationId.isBlank()) {
            return conversationId;
        }
        return UUID.randomUUID().toString();
    }

    private void populateAuthContext(Integer userId, String token, String userEmail) {
        if (userId != null) {
            AuthContextHolder.setUserId(userId);
        }
        if (token == null) {
            return;
        }
        AuthContextHolder.setBearerToken(token);
        String resolvedEmail = userEmail;
        if (resolvedEmail == null) {
            try {
                resolvedEmail = redisTemplate.opsForValue().get(TOKEN_EMAIL_KEY_PREFIX + token);
            } catch (Exception error) {
                log.warn("Query user email from Redis failed: {}", error.getMessage());
            }
        }
        if (resolvedEmail != null) {
            AuthContextHolder.setUserEmail(resolvedEmail);
            log.info("User email for tool calls: {}", resolvedEmail);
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
}
