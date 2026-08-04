package com.aitdc.controller.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.context.AuthContextHolder;
import com.aitdc.mcp.tool.DmhTrackDataTools;
import com.aitdc.mcp.tool.SkillTools;
import com.aitdc.model.BackendUser;
import com.aitdc.model.ChatHistory;
import com.aitdc.model.Skill;
import com.aitdc.mcp.tool.MusicTools;
import com.aitdc.mcp.tool.TdcTools;
import com.aitdc.rag.RagService;
import com.aitdc.service.SkillService;
import com.aitdc.service.chat.ChatHistoryService;
import com.aitdc.client.TdcApiClient;
import com.fasterxml.jackson.databind.ObjectMapper;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

@RestController
@RequestMapping("/ai-tdc/chat")
public class ChatController {

    private static final Logger log = LoggerFactory.getLogger(ChatController.class);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private static final String TOKEN_EMAIL_KEY_PREFIX = "ai-tdc:token-email:";

    private final ChatClient chatClient;
    private final ChatHistoryService chatHistoryService;
    private final TdcApiClient tdcApiClient;
    private final TdcTools tdcTools;
    private final DmhTrackDataTools dmhTrackDataTools;
    private final MusicTools musicTools;
    private final SkillTools skillTools;
    private final SkillService skillService;
    private final RagService ragService;
    private final StringRedisTemplate redisTemplate;

    public ChatController(ChatClient chatClient,
                          ChatHistoryService chatHistoryService,
                          TdcApiClient tdcApiClient,
                          TdcTools tdcTools,
                          DmhTrackDataTools dmhTrackDataTools,
                          MusicTools musicTools,
                          SkillTools skillTools,
                          SkillService skillService,
                          RagService ragService,
                          StringRedisTemplate redisTemplate) {
        this.chatClient = chatClient;
        this.chatHistoryService = chatHistoryService;
        this.tdcApiClient = tdcApiClient;
        this.tdcTools = tdcTools;
        this.dmhTrackDataTools = dmhTrackDataTools;
        this.musicTools = musicTools;
        this.skillTools = skillTools;
        this.skillService = skillService;
        this.ragService = ragService;
        this.redisTemplate = redisTemplate;
    }

    @PostMapping(value = "/send")
    public Flux<String> send(
            @RequestBody ChatRequest request,
            @RequestHeader(value = "Authorization", required = false) String authHeader) {

        log.info("ChatController.send() entered: message={}, conversationId={}",
                request.message() == null ? null : (request.message().length() > 50 ? request.message().substring(0, 50) + "..." : request.message()),
                request.conversationId());

        String sessionId = request.conversationId() != null && !request.conversationId().isBlank()
            ? request.conversationId()
            : UUID.randomUUID().toString();

        String token = extractToken(authHeader);
        String userEmail = null;
        Integer userId = null;
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        if (authentication != null && authentication.isAuthenticated()) {
            Object principal = authentication.getPrincipal();
            if (principal instanceof BackendUser user) {
                userId = user.getId();
                AuthContextHolder.setUserId(userId);
            }
        }

        if (token != null) {
            AuthContextHolder.setBearerToken(token);
            try {
                userEmail = redisTemplate.opsForValue().get(TOKEN_EMAIL_KEY_PREFIX + token);
            } catch (Exception e) {
                log.warn("Query user email from Redis failed: {}", e.getMessage());
            }
            if (userEmail != null) {
                AuthContextHolder.setUserEmail(userEmail);
                log.info("User email loaded from Redis for tool calls: {}", userEmail);
            }
        }

        Sinks.Many<String> sink = Sinks.many().multicast().onBackpressureBuffer();
        StringBuilder responseBuilder = new StringBuilder();

        try {
            // 历史从数据库取，不再要求前端把历史塞进请求体（对标 OpenAI/Anthropic: 历史由服务端按 session_id 回放）
            List<ChatHistory> history = chatHistoryService.getHistoryByUser(sessionId, userId, 20);

            String userMessage = request.message();
            if (request.kbIds() != null && !request.kbIds().isEmpty()) {
                String ragContext = ragService.retrieveContext(request.message(), 4, request.kbIds());
                if (ragContext != null && !ragContext.isBlank()) {
                    userMessage = "【参考资料】\n" + ragContext + "\n\n【问题】" + request.message();
                }
            }

            // 1. 先保存用户消息到 DB（结构化 JSONB：text + toolCalls）
            chatHistoryService.saveUserMessage(sessionId, userId, userMessage);

            // 工具装配：全部使用 @Tool 注解的静态工具类，不再动态注册
            List<ToolCallback> allTools = new ArrayList<>();
            allTools.addAll(java.util.Arrays.asList(ToolCallbacks.from(tdcTools)));
            allTools.addAll(java.util.Arrays.asList(ToolCallbacks.from(dmhTrackDataTools)));
            allTools.addAll(java.util.Arrays.asList(ToolCallbacks.from(musicTools)));
            allTools.addAll(java.util.Arrays.asList(ToolCallbacks.from(skillTools)));

            log.info("Total tools available: {}", allTools.size());

            // 每次请求 new 一个 wrapper 列表,以便独立收集本次会话工具调用记录
            List<ToolCallbackEventWrapper> wrappedTools = new ArrayList<>();
            for (ToolCallback tc : allTools) {
                wrappedTools.add(new ToolCallbackEventWrapper(tc, sink, OBJECT_MAPPER, token, userEmail));
            }

            // 2. 构造 Spring AI messages（对标 OpenAI messages 数组: system + 历史 + 当前用户消息）
            List<Message> messages = new ArrayList<>();
            messages.add(new org.springframework.ai.chat.messages.SystemMessage(buildSystemPrompt(userId)));

            for (ChatHistory h : history) {
                if (h.getContent() == null || h.getContent().getText() == null) {
                    continue;
                }
                String text = h.getContent().getText();
                if ("user".equals(h.getRole())) {
                    messages.add(new UserMessage(text));
                } else if ("assistant".equals(h.getRole())) {
                    messages.add(new AssistantMessage(text));
                }
            }
            messages.add(new UserMessage(userMessage));

            var promptSpec = chatClient.prompt().messages(messages);
            if (!wrappedTools.isEmpty()) {
                promptSpec.tools(wrappedTools.toArray(new ToolCallback[0]));
            }

            // 捕获 wrapper 列表用于 doOnComplete 收集工具调用记录
            final List<ToolCallbackEventWrapper> toolCallWrappers = wrappedTools;
            final Integer currentUser = userId;
            final String session = sessionId;

            promptSpec.stream().content()
                .doOnNext(chunk -> {
                    responseBuilder.append(chunk);
                    sink.tryEmitNext(escapeNewlines(chunk));
                })
                .doOnComplete(() -> {
                    if (!responseBuilder.isEmpty()) {
                        // 3. AI 完成后保存助手消息（含工具调用记录、模型信息）
                        List<com.aitdc.model.ToolCallRecord> allRecords = new ArrayList<>();
                        for (ToolCallbackEventWrapper w : toolCallWrappers) {
                            allRecords.addAll(w.getToolCallRecords());
                        }
                        chatHistoryService.saveAssistantMessage(
                            session, currentUser, responseBuilder.toString(),
                            allRecords, "spring-ai", null);
                    }
                    sink.tryEmitNext("[DONE]");
                    sink.tryEmitComplete();
                    AuthContextHolder.clear();
                })
                .doOnError(e -> {
                    AuthContextHolder.clear();
                    sink.tryEmitError(e);
                })
                .subscribe();

            return sink.asFlux();
        } catch (RuntimeException e) {
            AuthContextHolder.clear();
            return Flux.error(e);
        }
    }

    /**
     * 拉取指定会话的对话历史（前端在打开会话时调用，不再依赖 localStorage）。
     *
     * <p>对标 OpenAI GET /v1/messages?session_id=xxx 的设计：服务端按会话返回结构化消息列表。
     *
     * @param sessionId 会话ID
     * @param limit     最大返回条数（默认 50）
     * @return 按时间正序的消息 VO 列表
     */
    @GetMapping("/history")
    public List<ChatHistoryVo> history(
            @RequestParam(name = "session_id") String sessionId,
            @RequestParam(name = "limit", defaultValue = "50") Integer limit) {

        Integer userId = null;
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated()
            && authentication.getPrincipal() instanceof BackendUser user) {
            userId = user.getId();
        }
        List<ChatHistory> list = chatHistoryService.getHistoryByUser(sessionId, userId, limit);
        return list.stream().map(ChatHistoryVo::from).collect(Collectors.toList());
    }

    /**
     * 列出当前用户的所有会话（用于侧边栏历史列表）。
     *
     * <p>对标 OpenAI GET /v1/threads 列出会话列表。
     */
    @GetMapping("/sessions")
    public List<ChatHistoryVo> sessions(
            @RequestParam(name = "limit", defaultValue = "50") Integer limit) {
        Integer userId = null;
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated()
            && authentication.getPrincipal() instanceof BackendUser user) {
            userId = user.getId();
        }
        List<ChatHistory> list = chatHistoryService.listUserSessions(userId, limit);
        return list.stream().map(ChatHistoryVo::from).collect(Collectors.toList());
    }

    /**
     * 清空指定会话的历史记录。
     */
    @org.springframework.web.bind.annotation.DeleteMapping("/sessions/{sessionId}")
    public void clearSession(@org.springframework.web.bind.annotation.PathVariable String sessionId) {
        chatHistoryService.clearHistory(sessionId);
    }

    /**
     * 构造系统提示词（不含历史,历史通过 messages() API 传递）。
     */
    private String buildSystemPrompt(Integer userId) {
        StringBuilder systemPrompt = new StringBuilder();
        systemPrompt.append("你是 AI-TDC 智能助手，专注于音乐行业的数据分析与洞察。");
        systemPrompt.append("你可以调用可用的工具（Tool）来查询实时数据，");
        systemPrompt.append("包括音乐榜单数据、抖音传播数据、版权信息、曲目监控、技能搜索与安装等。");
        systemPrompt.append("当用户询问数据相关问题时，请优先调用合适的工具获取数据后再回答。");
        systemPrompt.append("工具名称以 tdc_ 开头，后面跟着 HTTP 方法和接口路径。");
        systemPrompt.append("调用工具时，将请求参数放在 params 对象中传入。");
        systemPrompt.append("\n\n常用平台 ID（plat_id 参数）：");
        systemPrompt.append("TME(腾讯音乐)=86, 网易云音乐=112, 汽水音乐=508, 华为音乐=341, ");
        systemPrompt.append("AppleMusic=75, Spotify=98, Youtube=102, 抖音=149, 咪咕音乐=132。");
        systemPrompt.append("\n\n调用工具时注意：");
        systemPrompt.append("1. 仔细阅读工具描述，理解接口用途和所需参数；");
        systemPrompt.append("2. 如果缺少必填参数（如 plat_id），根据用户意图合理推测并提供；");
        systemPrompt.append("3. 如果工具调用返回错误，根据错误信息调整参数后重试，不要只尝试一次就放弃；");
        systemPrompt.append("4. 查询歌曲数据时，必须先用搜索接口查询获取 asset_id，再用 asset_id 查询详细数据。");
        systemPrompt.append("\n\n歌曲数据查询流程（重要）：");
        systemPrompt.append("- 第一步：调用 track-mkt-kpi/new/query-data 接口，传入 plat_id 和 track_name（歌曲名）参数，获取歌曲列表和 asset_id；");
        systemPrompt.append("  例如：params={\"plat_id\":86, \"track_name\":\"心安之地\"}");
        systemPrompt.append("- 第二步：从第一步返回结果中获取 asset_id，调用 track-mkt-kpi/new/get-detail 接口，传入 plat_id、asset_id 和 idx（序号，从1开始）参数获取详情；");
        systemPrompt.append("  例如：params={\"plat_id\":86, \"asset_id\":\"xxx\", \"idx\":1}");
        systemPrompt.append("- 注意：track-mkt-kpi/new/get-detail 接口必填参数是 asset_id 和 idx，不是 song_name 或 artist_name。");
        systemPrompt.append("- 如果 track-mkt-kpi 查不到数据，可以尝试 dmh-track-data/songs 接口（参数 keyword=歌曲名）搜索歌曲。");

        if (userId != null) {
            List<Skill> installedSkills = skillService.listInstalledSkills(userId);
            if (installedSkills != null && !installedSkills.isEmpty()) {
                systemPrompt.append("\n\n【已安装技能】你已安装以下技能，当用户需要这些能力时请主动调用对应工具或按技能指引回答：\n");
                for (Skill s : installedSkills) {
                    systemPrompt.append("- ").append(s.getName());
                    if (s.getDescription() != null) {
                        systemPrompt.append("（").append(s.getDescription()).append("）");
                    }
                    if (s.getSystemPrompt() != null) {
                        systemPrompt.append("：").append(s.getSystemPrompt());
                    }
                    systemPrompt.append("\n");
                }
            }
        }

        systemPrompt.append("\n请用中文回答用户问题，并在回答中展示查询到的关键数据。");
        return systemPrompt.toString();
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

    private String escapeNewlines(String text) {
        if (text == null) return "";
        return text.replace("\r\n", "\n").replace("\n", "\ndata:");
    }

    private static class ToolCallbackEventWrapper implements ToolCallback {

        private final ToolCallback delegate;
        private final Sinks.Many<String> sink;
        private final ObjectMapper objectMapper;
        private final String bearerToken;
        private final String userEmail;
        private final List<com.aitdc.model.ToolCallRecord> records = new ArrayList<>();

        ToolCallbackEventWrapper(ToolCallback delegate, Sinks.Many<String> sink,
                                  ObjectMapper objectMapper, String bearerToken, String userEmail) {
            this.delegate = delegate;
            this.sink = sink;
            this.objectMapper = objectMapper;
            this.bearerToken = bearerToken;
            this.userEmail = userEmail;
        }

        @Override
        public org.springframework.ai.tool.definition.ToolDefinition getToolDefinition() {
            return delegate.getToolDefinition();
        }

        @Override
        public String call(String toolInput) {
            String toolName = getToolDefinition().name();
            log.info("Tool called: {}, input: {}", toolName, toolInput);
            emitEvent(toolName, "running", toolInput, null);
            try {
                Integer userId = AuthContextHolder.getUserId();
                if (bearerToken != null) {
                    AuthContextHolder.setBearerToken(bearerToken);
                }
                if (userEmail != null) {
                    AuthContextHolder.setUserEmail(userEmail);
                }
                if (userId != null) {
                    AuthContextHolder.setUserId(userId);
                }
                String result = delegate.call(toolInput);
                String summary = result != null && result.length() > 200
                    ? result.substring(0, 200) + "..."
                    : result;
                log.info("Tool result: {}, status: success, length: {}",
                    toolName, result != null ? result.length() : 0);
                emitEvent(toolName, "success", null, summary);
                addRecord(toolName, toolInput, summary, "success");
                return result;
            } catch (RuntimeException e) {
                log.error("Tool error: {}, error: {}", toolName, e.getMessage(), e);
                String errorMsg = e.getMessage() != null ? e.getMessage() : "未知错误";
                emitEvent(toolName, "error", null, errorMsg);
                addRecord(toolName, toolInput, errorMsg, "error");
                return "{\"error\": \"" + errorMsg.replace("\"", "'") + "\"}";
            } finally {
                AuthContextHolder.clear();
            }
        }

        List<com.aitdc.model.ToolCallRecord> getToolCallRecords() {
            return records;
        }

        private void addRecord(String name, String args, String result, String status) {
            com.aitdc.model.ToolCallRecord record = new com.aitdc.model.ToolCallRecord();
            record.setName(name);
            record.setArgs(args);
            record.setResult(result);
            record.setStatus(status);
            records.add(record);
        }

        private void emitEvent(String toolName, String status, String args, String result) {
            try {
                var event = objectMapper.createObjectNode();
                event.put("tool_name", toolName);
                event.put("status", status);
                if (args != null) event.put("args", args);
                if (result != null) event.put("result", result);
                String json = objectMapper.writeValueAsString(event);
                sink.tryEmitNext("tool_call:" + json);
            } catch (Exception ignored) {
            }
        }
    }
}
