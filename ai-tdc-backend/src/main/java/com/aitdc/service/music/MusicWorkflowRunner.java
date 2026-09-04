package com.aitdc.service.music;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.bsc.langgraph4j.action.AsyncNodeAction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.aitdc.dto.MusicGenerateResult;
import com.aitdc.model.workflow.MusicWorkflowDefinition;
import com.aitdc.model.workflow.MusicWorkflowDefinition.WorkflowEdge;
import com.aitdc.model.workflow.MusicWorkflowDefinition.WorkflowNode;
import com.aitdc.model.workflow.NodeExecutionLog;

/**
 * AI 音乐生成工作流执行引擎（定义驱动）。
 *
 * <p>基于节点+边定义按拓扑顺序执行，支持两种模式：
 * <ul>
 *   <li>一键全流程 {@link #runFull(MusicWorkflowDefinition, Map)}：一次性跑完所有节点并返回全部日志</li>
 *   <li>单步调试 {@link #runNext(MusicWorkflowRun)}：每次执行一个未运行节点，由前端逐步推进</li>
 * </ul>
 * 节点动作基于 LangGraph4j 的 {@link AsyncNodeAction} 语义实现，共享同一份状态 Map。</p>
 *
 * <p>节点类型：
 * <ul>
 *   <li>input          收集用户参数（prompt/lyrics/title/style/mode）</li>
 *   <li>llm-lyrics     AI 写词：auto 模式用 LLM 生成歌词草稿，custom 模式用用户歌词</li>
 *   <li>generate-music 调用 MiniMax 创建音乐生成任务</li>
 *   <li>poll-status    轮询任务状态，直至成功并取回音频地址</li>
 *   <li>output         组装最终结果 Markdown</li>
 * </ul>
 *
 * @author ai-tdc
 * @date 2026-09-03
 */
@Component
public class MusicWorkflowRunner {

    private static final Logger log = LoggerFactory.getLogger(MusicWorkflowRunner.class);

    /** 业务节点 id（前后端约定，用于 React Flow 画布渲染） */
    public static final String NODE_INPUT = "input";
    public static final String NODE_LLM_LYRICS = "llm-lyrics";
    public static final String NODE_GENERATE = "generate-music";
    public static final String NODE_POLL = "poll-status";
    public static final String NODE_OUTPUT = "output";

    /** 状态通道 key */
    private static final String KEY_GENERATED_LYRICS = "generated_lyrics";
    private static final String KEY_TASK_ID = "task_id";
    private static final String KEY_AUDIO_URL = "audio_url";
    private static final String KEY_SONG_NAME = "song_name";
    private static final String KEY_RESULT = "result";

    /** 状态轮询参数（fal 队列生成通常需 30~90s，放宽到 60 次 × 2s=120s） */
    private static final int POLL_MAX_ATTEMPTS = 60;
    private static final long POLL_SLEEP_MS = 2000L;

    /** MiniMax 深度思考返回中，"正文"前的独立 response 分隔符 */
    private static final Pattern RESPONSE_SPLIT = Pattern.compile("(^|\\s)response(\\s|$)");

    private final MusicService musicService;
    private final ChatClient chatClient;
    // 项目未向容器暴露 Jackson ObjectMapper bean，这里自建实例按需解析 MiniMax 响应
    private final ObjectMapper objectMapper = new ObjectMapper();

    public MusicWorkflowRunner(MusicService musicService,
                               ChatClient chatClient) {
        this.musicService = musicService;
        this.chatClient = chatClient;
    }

    /**
     * 返回给定定义下节点的**拓扑顺序**。
     * <p>供单步调试时按序执行；存在环时抛出 {@link IllegalStateException}。</p>
     *
     * @return 有序的节点 id 列表
     */
    public List<String> orderNodes(MusicWorkflowDefinition definition) {
        List<WorkflowNode> nodes = definition.nodes();
        // id -> 后继节点 id 列表
        Map<String, List<String>> adjacency = new HashMap<>();
        Map<String, Integer> inDegree = new HashMap<>();
        for (WorkflowNode node : nodes) {
            adjacency.putIfAbsent(node.id(), new ArrayList<>());
            inDegree.put(node.id(), 0);
        }
        for (WorkflowEdge edge : definition.edges()) {
            List<String> nexts = adjacency.computeIfAbsent(edge.source(), k -> new ArrayList<>());
            nexts.add(edge.target());
            inDegree.merge(edge.target(), 1, Integer::sum);
        }

        // Kahn 拓扑排序
        Deque<WorkflowNode> ready = new ArrayDeque<>();
        List<WorkflowNode> ordered = new ArrayList<>();
        for (WorkflowNode node : nodes) {
            if (inDegree.getOrDefault(node.id(), 0) == 0) {
                ready.offer(node);
            }
        }
        while (!ready.isEmpty()) {
            WorkflowNode node = ready.poll();
            ordered.add(node);
            for (String next : adjacency.getOrDefault(node.id(), List.of())) {
                int deg = inDegree.merge(next, -1, Integer::sum);
                if (deg == 0) {
                    WorkflowNode nextNode = findNode(nodes, next);
                    if (nextNode != null) {
                        ready.offer(nextNode);
                    }
                }
            }
        }
        if (ordered.size() != nodes.size()) {
            throw new IllegalStateException("工作流定义存在环，无法执行");
        }
        return ordered.stream().map(WorkflowNode::id).toList();
    }

    private WorkflowNode findNode(List<WorkflowNode> nodes, String id) {
        return nodes.stream().filter(n -> n.id().equals(id)).findFirst().orElse(null);
    }

    /**
     * 一键全流程：按拓扑顺序执行所有节点，返回全部执行日志。
     *
     * @param definition 工作流定义
     * @param params     用户输入参数
     * @return 全部节点日志
     */
    public List<NodeExecutionLog> runFull(MusicWorkflowDefinition definition, Map<String, Object> params) {
        List<String> order = orderNodes(definition);
        Map<String, Object> state = new HashMap<>();
        initializeState(state, params);
        List<NodeExecutionLog> logs = new ArrayList<>();
        for (String nodeId : order) {
            WorkflowNode node = findNode(definition.nodes(), nodeId);
            if (node == null) {
                continue;
            }
            logs.add(executeNode(node, state));
        }
        return logs;
    }

    /**
     * 单步调试：执行下一个未运行的节点，更新运行上下文并返回该节点日志。
     *
     * @param run 运行上下文（含进度与累计状态）
     * @return 本次执行节点的日志；若所有节点已执行完毕，返回 null
     */
    public NodeExecutionLog runNext(MusicWorkflowRun run) {
        List<String> order = orderNodes(run.getDefinition());
        if (run.getExecutedCount() >= order.size()) {
            run.setFinished(true);
            return null;
        }
        initializeState(run.getState(), run.getParams());
        String nodeId = order.get(run.getExecutedCount());
        WorkflowNode node = findNode(run.getDefinition().nodes(), nodeId);
        NodeExecutionLog logItem = executeNode(node, run.getState());
        run.getLogs().add(logItem);
        run.setExecutedCount(run.getExecutedCount() + 1);
        if (run.getExecutedCount() >= order.size()) {
            run.setFinished(true);
        }
        return logItem;
    }

    /** 首次执行时把用户参数灌入共享状态（幂等，已存在则不覆盖） */
    private void initializeState(Map<String, Object> state, Map<String, Object> params) {
        if (state.containsKey("_params_inited")) {
            return;
        }
        params.forEach(state::put);
        state.put("_params_inited", true);
    }

    /**
     * 执行单个节点：根据节点类型分发到对应动作，就地更新 state 并返回日志。
     */
    private NodeExecutionLog executeNode(WorkflowNode node, Map<String, Object> state) {
        long start = System.currentTimeMillis();
        try {
            String output = switch (node.type()) {
                case NODE_INPUT -> runInput(state);
                case NODE_LLM_LYRICS -> runLlmLyrics(state);
                case NODE_GENERATE -> runGenerateMusic(state);
                case NODE_POLL -> runPollStatus(state);
                case NODE_OUTPUT -> runOutput(state);
                default -> throw new IllegalArgumentException("未知节点类型: " + node.type());
            };
            long cost = System.currentTimeMillis() - start;
            return new NodeExecutionLog(node.id(), node.type(), node.label(),
                    cost > 0 ? ("[" + cost + "ms] " + output) : output, null);
        } catch (Exception e) {
            log.warn("workflow node failed: node={} type={} error={}", node.id(), node.type(), e.getMessage());
            return new NodeExecutionLog(node.id(), node.type(), node.label(), null, e.getMessage());
        }
    }

    // ---------- 节点动作 ----------

    /** input：回显收集到的参数 */
    private String runInput(Map<String, Object> state) {
        return "已接收参数：prompt=" + str(state, "prompt")
                + ", style=" + str(state, "style")
                + ", mode=" + str(state, "mode");
    }

    /** llm-lyrics：auto 走 MiniMax 官方写词（失败回退 LLM），custom 用用户歌词 */
    private String runLlmLyrics(Map<String, Object> state) {
        String mode = str(state, "mode");
        String userLyrics = str(state, "lyrics");
        if ("custom".equals(mode) && !userLyrics.isBlank()) {
            state.put(KEY_GENERATED_LYRICS, userLyrics);
            return "使用自定义歌词，长度 " + userLyrics.length() + " 字";
        }
        String lyrics = generateLyricsWithMiniMax(state);
        state.put(KEY_GENERATED_LYRICS, lyrics);
        return "已生成歌词草稿：\n" + lyrics;
    }

    /**
     * generate-music：调用 MiniMax 生成歌曲。
     * <p>官方接口为同步返回，成功即直出音频 URL；兼容异步 task_id 形态。</p>
     */
    private String runGenerateMusic(Map<String, Object> state) {
        String lyrics = str(state, KEY_GENERATED_LYRICS);
        String mode = str(state, "mode");
        MusicGenerateResult result = musicService.generateMusic(
                str(state, "prompt"),
                lyrics.isBlank() ? null : lyrics,
                str(state, "title"),
                str(state, "style"),
                mode.isBlank() ? "auto" : mode);

        if ("error".equals(result.status()) || (result.audioUrl() == null && result.taskId() == null)) {
            String msg = result.message() != null && !result.message().isBlank()
                    ? result.message() : "音乐生成失败";
            throw new IllegalStateException(msg);
        }
        if (result.audioUrl() != null && !result.audioUrl().isBlank()) {
            state.put(KEY_AUDIO_URL, result.audioUrl());
            state.put(KEY_SONG_NAME, result.songName() == null ? "" : result.songName());
            return "歌曲已生成，audio_url=" + result.audioUrl();
        }
        state.put(KEY_TASK_ID, result.taskId());
        return "已创建任务 task_id=" + result.taskId();
    }

    /** poll-status：同步场景直接跳过，异步场景轮询任务直到成功 */
    private String runPollStatus(Map<String, Object> state) {
        // 同步返回时已直出音频，无需轮询
        if (!str(state, KEY_AUDIO_URL).isBlank()) {
            return "已获取音频链接：" + str(state, KEY_AUDIO_URL);
        }
        String taskId = str(state, KEY_TASK_ID);
        // 无任务可查（多为上前一步生成失败）：直接提示，避免无谓空轮询
        if (taskId.isBlank()) {
            return "无待轮询任务，请查看「生成歌曲」节点日志";
        }
        for (int attempt = 1; attempt <= POLL_MAX_ATTEMPTS; attempt++) {
            String response = musicService.getMusicStatus(taskId);
            Map<String, String> info = parseAudioInfo(response);
            String status = info.get("status");
            if ("success".equals(status)) {
                state.put(KEY_AUDIO_URL, info.getOrDefault("audio_url", ""));
                state.put(KEY_SONG_NAME, info.getOrDefault("song_name", ""));
                return "任务完成，audio_url=" + info.getOrDefault("audio_url", "");
            }
            if ("failed".equals(status) || "error".equals(status)) {
                throw new IllegalStateException("音乐生成失败: " + response);
            }
            sleep(POLL_SLEEP_MS);
        }
        throw new IllegalStateException("轮询超时（" + POLL_MAX_ATTEMPTS + " 次），任务未完成");
    }

    /** output：组装最终结果 */
    private String runOutput(Map<String, Object> state) {
        String lyrics = str(state, KEY_GENERATED_LYRICS);
        String url = str(state, KEY_AUDIO_URL);
        String songName = str(state, KEY_SONG_NAME);
        String style = str(state, "style");

        StringBuilder sb = new StringBuilder();
        sb.append("## 🎵 歌曲生成完成\n\n");
        if (!songName.isBlank()) {
            sb.append("**歌曲名**：" + songName + "\n\n");
        }
        if (!style.isBlank()) {
            sb.append("**风格**：" + style + "\n\n");
        }
        if (!lyrics.isBlank()) {
            sb.append("**歌词**：\n").append(lyrics).append("\n\n");
        }
        if (!url.isBlank()) {
            sb.append("**试听**：\n\n<audio controls src=\"").append(url).append("\"></audio>");
        }
        String result = sb.toString();
        state.put(KEY_RESULT, result);
        return result;
    }

    // ---------- 私有工具 ----------

    /** auto 模式写词：优先 MiniMax 官方歌词接口，失败回退 LLM 草稿 */
    private String generateLyricsWithMiniMax(Map<String, Object> state) {
        try {
            String lyrics = musicService.generateLyrics(str(state, "prompt"), str(state, "title"));
            if (lyrics != null && !lyrics.isBlank()) {
                return lyrics;
            }
        } catch (Exception e) {
            log.warn("MiniMax 写词失败，回退 LLM。error={}", e.getMessage());
        }
        return generateLyrics(str(state, "prompt"));
    }

    private String generateLyrics(String prompt) {
        String system = "你是一位专业作词人，直接根据用户描述创作歌词，不要询问更多信息，不要解释。"
                + "创作一首结构完整的中文歌曲歌词，包含主歌、副歌，风格贴合描述。只输出歌词正文，不要额外说明。";
        try {
            String lyrics = chatClient.prompt()
                    .system(system)
                    .user(prompt)
                    .call()
                    .content();
            if (lyrics == null || lyrics.isBlank()) {
                throw new IllegalStateException("LLM 未返回歌词内容");
            }
            // 剥离模型思考过程（thinking 内容），避免污染歌词正文
            return stripThinking(lyrics).trim();
        } catch (Exception e) {
            log.warn("LLM 生成歌词失败，回退为描述文案。error={}", e.getMessage());
            return "（自动生成）" + prompt;
        }
    }

    /**
     * 剥离 LLM 返回中包裹的"思考过程"内容。
     * <p>MiniMax 深度思考模式返回格式为 {@code thinking<思考文本>response<正文>}
     * （思考以 thinking 开头、正文以独立 response 分隔）或 XML 标签包裹
     * （&lt;thinking&gt;....&lt;/thinking&gt;）。这里优先按 response 分隔处理，
     * 无 response 时退回按 XML 标签成对剥离。</p>
     *
     * @param text 原始返回文本
     * @return 仅保留正文内容的文本
     */
    private String stripThinking(String text) {
        if (text == null) {
            return text;
        }
        String result = text;
        // MiniMax 深度思考用 <thinking>...</thinking>；"think" 在前可同时覆盖 <thinking>/<think> 两种拼写
        for (String tag : new String[]{"deepseek_think", "think", "reasoning", "reason"}) {
            String open = "<" + tag;
            String close = "</" + tag + ">";
            // 循环剥离同一标签嵌套的多块思考内容
            while (true) {
                int openIdx = result.toLowerCase().indexOf(open.toLowerCase());
                int closeIdx = result.indexOf(close);
                if (openIdx < 0 || closeIdx < 0 || closeIdx < openIdx) {
                    break;
                }
                result = result.substring(0, openIdx) + result.substring(closeIdx + close.length());
            }
        }
        // 仅当未发生 XML 剥离时才退化为按独立 response 分隔（规避思考文本误匹配）
        if (result.equals(text)) {
            Matcher m = RESPONSE_SPLIT.matcher(result);
            if (m.find()) {
                String body = result.substring(m.end());
                if (!body.trim().isBlank()) {
                    result = body;
                }
            }
        }
        return result;
    }

    /** 解析任务状态与音频信息，返回 status/audio_url/song_name */
    private Map<String, String> parseAudioInfo(String response) {
        Map<String, String> info = new HashMap<>();
        try {
            JsonNode root = objectMapper.readTree(response);
            info.put("status", root.path("status").asText(""));
            JsonNode data = root.path("data");
            if (data.isObject()) {
                info.put("audio_url", data.path("audio_url").asText(""));
                info.put("song_name", data.path("song_name").asText(""));
            }
        } catch (Exception e) {
            log.warn("解析任务状态失败: {}", e.getMessage());
            info.put("status", "parsing_error");
        }
        return info;
    }

    private String str(Map<String, Object> state, String key) {
        Object value = state.get(key);
        return value == null ? "" : String.valueOf(value);
    }

    private void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("轮询被打断", e);
        }
    }
}