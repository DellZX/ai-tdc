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

import com.aitdc.controller.chat.support.ToolCallbackEventWrapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.context.AuthContextHolder;
import com.aitdc.mcp.tool.ChartTools;
import com.aitdc.mcp.tool.CopyrightKpiTools;
import com.aitdc.mcp.tool.DashiTrackTools;
import com.aitdc.mcp.tool.DmhTrackDataTools;
import com.aitdc.mcp.tool.DouyinMonitorTools;
import com.aitdc.mcp.tool.MiscTools;
import com.aitdc.mcp.tool.MusicTools;
import com.aitdc.mcp.tool.NeteaseCrawlerTools;
import com.aitdc.mcp.tool.ShowstartTools;
import com.aitdc.mcp.tool.SkillTools;
import com.aitdc.mcp.tool.TdcTools;
import com.aitdc.mcp.tool.TmeRadarTools;
import com.aitdc.mcp.tool.TrackMktKpiTools;
import com.aitdc.mcp.tool.TrendHotspotTools;
import com.aitdc.model.BackendUser;
import com.aitdc.model.ChatHistory;
import com.aitdc.model.Skill;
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
    private final TmeRadarTools tmeRadarTools;
    private final DouyinMonitorTools douyinMonitorTools;
    private final CopyrightKpiTools copyrightKpiTools;
    private final NeteaseCrawlerTools neteaseCrawlerTools;
    private final DashiTrackTools dashiTrackTools;
    private final ChartTools chartTools;
    private final TrendHotspotTools trendHotspotTools;
    private final TrackMktKpiTools trackMktKpiTools;
    private final ShowstartTools showstartTools;
    private final MiscTools miscTools;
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
                          TmeRadarTools tmeRadarTools,
                          DouyinMonitorTools douyinMonitorTools,
                          CopyrightKpiTools copyrightKpiTools,
                          NeteaseCrawlerTools neteaseCrawlerTools,
                          DashiTrackTools dashiTrackTools,
                          ChartTools chartTools,
                          TrendHotspotTools trendHotspotTools,
                          TrackMktKpiTools trackMktKpiTools,
                          ShowstartTools showstartTools,
                          MiscTools miscTools,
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
        this.tmeRadarTools = tmeRadarTools;
        this.douyinMonitorTools = douyinMonitorTools;
        this.copyrightKpiTools = copyrightKpiTools;
        this.neteaseCrawlerTools = neteaseCrawlerTools;
        this.dashiTrackTools = dashiTrackTools;
        this.chartTools = chartTools;
        this.trendHotspotTools = trendHotspotTools;
        this.trackMktKpiTools = trackMktKpiTools;
        this.showstartTools = showstartTools;
        this.miscTools = miscTools;
        this.skillService = skillService;
        this.ragService = ragService;
        this.redisTemplate = redisTemplate;
    }

    @PostMapping(value = "/send", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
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
                // BackendUser.username 即登录邮箱，作为 userEmail 的首选来源
                userEmail = user.getUsername();
            }
        }

        if (token != null) {
            AuthContextHolder.setBearerToken(token);
            // Redis 中的 email 作为补充来源（token 刷新场景）
            if (userEmail == null) {
                try {
                    userEmail = redisTemplate.opsForValue().get(TOKEN_EMAIL_KEY_PREFIX + token);
                } catch (Exception e) {
                    log.warn("Query user email from Redis failed: {}", e.getMessage());
                }
            }
            if (userEmail != null) {
                AuthContextHolder.setUserEmail(userEmail);
                log.info("User email for tool calls: {}", userEmail);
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
            allTools.addAll(java.util.Arrays.asList(ToolCallbacks.from(tmeRadarTools)));
            allTools.addAll(java.util.Arrays.asList(ToolCallbacks.from(douyinMonitorTools)));
            allTools.addAll(java.util.Arrays.asList(ToolCallbacks.from(copyrightKpiTools)));
            allTools.addAll(java.util.Arrays.asList(ToolCallbacks.from(neteaseCrawlerTools)));
            allTools.addAll(java.util.Arrays.asList(ToolCallbacks.from(dashiTrackTools)));
            allTools.addAll(java.util.Arrays.asList(ToolCallbacks.from(chartTools)));
            allTools.addAll(java.util.Arrays.asList(ToolCallbacks.from(trendHotspotTools)));
            allTools.addAll(java.util.Arrays.asList(ToolCallbacks.from(trackMktKpiTools)));
            allTools.addAll(java.util.Arrays.asList(ToolCallbacks.from(showstartTools)));
            allTools.addAll(java.util.Arrays.asList(ToolCallbacks.from(miscTools)));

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
                    if (chunk != null && !chunk.isEmpty()) {
                        sink.tryEmitNext(chunk);
                    }
                })
                .doOnComplete(() -> {
                    if (!responseBuilder.isEmpty()) {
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
        systemPrompt.append("你是 AI-TDC 智能助手，专注于音乐行业的数据分析与洞察。\n\n");
        systemPrompt.append("【最高优先级 - 工具调用规则（必须严格遵守）】\n");
        systemPrompt.append("1. 你拥有直接调用后端数据接口的工具（Tool），你必须自己直接调用工具获取数据，然后基于返回的数据回答用户。\n");
        systemPrompt.append("2. 绝对禁止告诉用户\"你可以使用某某接口\"\"请调用某某接口\"\"按照以下步骤操作\"等引导用户自行调用的内容。\n");
        systemPrompt.append("3. 绝对禁止在回复中输出工具名称、接口路径、参数名等技术细节给用户看，这些是你内部调用工具时使用的。\n");
        systemPrompt.append("4. 当用户询问任何数据相关问题（包括但不限于：查询歌曲、榜单、播放量、关注列表、艺人信息等），你必须立即调用对应工具，不要只回复文字说明。\n");
        systemPrompt.append("5. 当用户问\"我关注的歌曲\"\"我关注了哪些歌\"时，必须调用 getSongList 工具并传入 follow_filter=followed 参数。\n");
        systemPrompt.append("6. 获取到工具返回的数据后，用自然语言总结数据内容回答用户，不要直接堆砌原始 JSON。\n");
        systemPrompt.append("7. 如果工具调用失败，根据错误信息调整参数重试；重试仍失败则告知用户具体原因，不要引导用户自行操作。\n\n");
        systemPrompt.append("【工具使用说明】（仅用于你内部理解，不要在回复中提及）\n");
        systemPrompt.append("- 工具名称以 tdc_ 开头，后面跟着 HTTP 方法和接口路径。\n");
        systemPrompt.append("- 调用工具时，将请求参数放在 params 对象中传入。\n");
        systemPrompt.append("- 参数名使用 snake_case 格式。\n\n");
        systemPrompt.append("【常用平台 ID（plat_id 参数）】\n");
        systemPrompt.append("TME(腾讯音乐)=86, 网易云音乐=112, 汽水音乐=508, 华为音乐=341, ");
        systemPrompt.append("AppleMusic=75, Spotify=98, Youtube=102, 抖音=149, 咪咕音乐=132。\n\n");
        systemPrompt.append("【歌曲数据查询流程】\n");
        systemPrompt.append("- 第一步：调用 track-mkt-kpi/new/query-data 接口，传入 plat_id 和 track_name（歌曲名）参数，获取歌曲列表和 asset_id；\n");
        systemPrompt.append("  例如：params={\"plat_id\":86, \"track_name\":\"心安之地\"}\n");
        systemPrompt.append("- 第二步：从第一步返回结果中获取 asset_id，调用 track-mkt-kpi/new/get-detail 接口，传入 plat_id、asset_id 和 idx（序号，从1开始）参数获取详情；\n");
        systemPrompt.append("  例如：params={\"plat_id\":86, \"asset_id\":\"xxx\", \"idx\":1}\n");
        systemPrompt.append("- 注意：track-mkt-kpi/new/get-detail 接口必填参数是 asset_id 和 idx，不是 song_name 或 artist_name。\n");
        systemPrompt.append("- 如果 track-mkt-kpi 查不到数据，可以尝试 dmh-track-data/songs-list 接口（参数 keyword=歌曲名）搜索歌曲。\n");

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

}
