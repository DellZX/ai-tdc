package com.aitdc.service.chat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import com.aitdc.context.AuthContextHolder;
import com.aitdc.controller.chat.ChatRequest;
import com.aitdc.controller.chat.support.ToolCallbackEventWrapper;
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
import com.aitdc.model.ToolCallRecord;
import com.aitdc.rag.RagService;
import com.aitdc.service.SkillService;
import com.aitdc.service.permission.CurrentUserService;
import com.fasterxml.jackson.databind.ObjectMapper;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

@Service
public class ChatApplicationService {

    private static final Logger log = LoggerFactory.getLogger(ChatApplicationService.class);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final String TOKEN_EMAIL_KEY_PREFIX = "ai-tdc:token-email:";
    private static final int HISTORY_LIMIT = 20;

    private final ChatClient chatClient;
    private final ChatHistoryService chatHistoryService;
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
    private final CurrentUserService currentUserService;

    public ChatApplicationService(ChatClient chatClient,
                                  ChatHistoryService chatHistoryService,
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
                                  StringRedisTemplate redisTemplate,
                                  CurrentUserService currentUserService) {
        this.chatClient = chatClient;
        this.chatHistoryService = chatHistoryService;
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
        this.currentUserService = currentUserService;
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
        BackendUser currentUser = currentUserService.getCurrentUser();
        Integer userId = currentUser == null ? null : currentUser.getId();
        String userEmail = currentUser == null ? null : currentUser.getUsername();
        String token = extractToken(authHeader);

        populateAuthContext(userId, token, userEmail);

        Sinks.Many<String> sink = Sinks.many().multicast().onBackpressureBuffer();
        StringBuilder responseBuilder = new StringBuilder();

        try {
            List<ChatHistory> history = chatHistoryService.getHistoryByUser(sessionId, userId, HISTORY_LIMIT);
            String userMessage = buildUserMessage(request);
            chatHistoryService.saveUserMessage(sessionId, userId, userMessage);

            List<ToolCallbackEventWrapper> wrappedTools = buildWrappedTools(token, userEmail, sink);
            List<Message> messages = buildMessages(history, userMessage, userId);

            var promptSpec = chatClient.prompt().messages(messages);
            if (!wrappedTools.isEmpty()) {
                promptSpec.tools(wrappedTools.toArray(new ToolCallback[0]));
            }

            final List<ToolCallbackEventWrapper> toolCallWrappers = wrappedTools;
            final Integer currentUserId = userId;
            final String currentSessionId = sessionId;

            promptSpec.stream().content()
                .doOnNext(chunk -> {
                    responseBuilder.append(chunk);
                    if (chunk != null && !chunk.isEmpty()) {
                        sink.tryEmitNext(chunk);
                    }
                })
                .doOnComplete(() -> {
                    List<ToolCallRecord> allRecords = collectToolCallRecords(toolCallWrappers);
                    if (!responseBuilder.isEmpty() || !allRecords.isEmpty()) {
                        chatHistoryService.saveAssistantMessage(
                            currentSessionId,
                            currentUserId,
                            responseBuilder.toString(),
                            allRecords,
                            "spring-ai",
                            null
                        );
                    }
                    sink.tryEmitNext("[DONE]");
                    sink.tryEmitComplete();
                    AuthContextHolder.clear();
                })
                .doOnError(error -> {
                    AuthContextHolder.clear();
                    sink.tryEmitError(error);
                })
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

    private String resolveSessionId(String conversationId) {
        if (conversationId != null && !conversationId.isBlank()) {
            return conversationId;
        }
        return UUID.randomUUID().toString();
    }

    private String buildUserMessage(ChatRequest request) {
        if (request.kbIds() == null || request.kbIds().isEmpty()) {
            return request.message();
        }
        String ragContext = ragService.retrieveContext(request.message(), 4, request.kbIds());
        if (ragContext == null || ragContext.isBlank()) {
            return request.message();
        }
        return "【参考资料】\n" + ragContext + "\n\n【问题】" + request.message();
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

    private List<ToolCallbackEventWrapper> buildWrappedTools(String token,
                                                             String userEmail,
                                                             Sinks.Many<String> sink) {
        List<ToolCallbackEventWrapper> wrappedTools = new ArrayList<>();
        for (ToolCallback callback : buildAllTools()) {
            wrappedTools.add(new ToolCallbackEventWrapper(callback, sink, OBJECT_MAPPER, token, userEmail));
        }
        return wrappedTools;
    }

    private List<Message> buildMessages(List<ChatHistory> history, String userMessage, Integer userId) {
        List<Message> messages = new ArrayList<>();
        messages.add(new org.springframework.ai.chat.messages.SystemMessage(buildSystemPrompt(userId)));
        for (ChatHistory item : history) {
            if (item.getContent() == null || item.getContent().getText() == null) {
                continue;
            }
            String text = item.getContent().getText();
            if ("user".equals(item.getRole())) {
                messages.add(new UserMessage(text));
            } else if ("assistant".equals(item.getRole())) {
                messages.add(new AssistantMessage(text));
            }
        }
        messages.add(new UserMessage(userMessage));
        return messages;
    }

    private List<ToolCallback> buildAllTools() {
        List<ToolCallback> allTools = new ArrayList<>();
        addCallbacks(allTools, tdcTools);
        addCallbacks(allTools, dmhTrackDataTools);
        addCallbacks(allTools, musicTools);
        addCallbacks(allTools, skillTools);
        addCallbacks(allTools, tmeRadarTools);
        addCallbacks(allTools, douyinMonitorTools);
        addCallbacks(allTools, copyrightKpiTools);
        addCallbacks(allTools, neteaseCrawlerTools);
        addCallbacks(allTools, dashiTrackTools);
        addCallbacks(allTools, chartTools);
        addCallbacks(allTools, trendHotspotTools);
        addCallbacks(allTools, trackMktKpiTools);
        addCallbacks(allTools, showstartTools);
        addCallbacks(allTools, miscTools);
        log.info("Total tools available: {}", allTools.size());
        return allTools;
    }

    private void addCallbacks(List<ToolCallback> allTools, Object toolBean) {
        allTools.addAll(Arrays.asList(ToolCallbacks.from(toolBean)));
    }

    private List<ToolCallRecord> collectToolCallRecords(List<ToolCallbackEventWrapper> wrappers) {
        List<ToolCallRecord> records = new ArrayList<>();
        for (ToolCallbackEventWrapper wrapper : wrappers) {
            records.addAll(wrapper.getToolCallRecords());
        }
        return records;
    }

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
                for (Skill skill : installedSkills) {
                    systemPrompt.append("- ").append(skill.getName());
                    if (skill.getDescription() != null) {
                        systemPrompt.append("（").append(skill.getDescription()).append("）");
                    }
                    if (skill.getSystemPrompt() != null) {
                        systemPrompt.append("：").append(skill.getSystemPrompt());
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
