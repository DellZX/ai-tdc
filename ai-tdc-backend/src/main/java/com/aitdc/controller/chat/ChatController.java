package com.aitdc.controller.chat;

import java.util.List;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.dto.ChatRequest;
import com.aitdc.dto.SessionForkRequest;
import com.aitdc.dto.TurnReplayRequest;
import com.aitdc.vo.ChatHistoryVo;
import com.aitdc.vo.ChatModelVo;
import com.aitdc.vo.SessionForkResultVo;
import com.aitdc.vo.SessionTraceVo;
import com.aitdc.vo.TurnReplayResultVo;
import com.aitdc.service.chat.ChatApplicationService;
import com.aitdc.service.chat.ModelCatalogService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import reactor.core.publisher.Flux;

@RestController
@Validated
@RequestMapping("/ai-tdc/chat")
public class ChatController {

    private final ChatApplicationService chatApplicationService;
    private final com.aitdc.service.chat.TurnReplayService turnReplayService;
    private final ModelCatalogService modelCatalogService;

    public ChatController(ChatApplicationService chatApplicationService,
                          com.aitdc.service.chat.TurnReplayService turnReplayService,
                          ModelCatalogService modelCatalogService) {
        this.chatApplicationService = chatApplicationService;
        this.turnReplayService = turnReplayService;
        this.modelCatalogService = modelCatalogService;
    }

    /**
     * 动态查询可选模型列表（DeepSeek / MiniMax 各自的 /models 接口聚合）。
     *
     * <p>厂商新增/下线模型时前端下拉自动跟随，无需改代码。
     * 结果后端缓存 10 分钟；全部厂商失败时返回内置默认列表兜底。</p>
     */
    @GetMapping("/models")
    public List<ChatModelVo> models() {
        return modelCatalogService.listModels();
    }

    /**
     * SSE 流式对话。
     *
     * <p>响应头说明：
     * <ul>
     *   <li>Cache-Control 追加 no-transform：HTTP 标准指令，禁止中间层改写响应体。
     *       前端开发服务器的 gzip 压缩中间件见到该标记会跳过本响应——
     *       否则整条 SSE 流会被压缩层缓冲到结束才一次性下发，前端失去打字机流式效果</li>
     *   <li>X-Accel-Buffering: no：生产环境 nginx 反代默认缓冲代理响应，
     *       该头通知 nginx 对本响应禁用缓冲，保证每个 chunk 立即透传</li>
     * </ul>
     */
    @PostMapping(value = "/send", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> send(
            @Valid @RequestBody ChatRequest request,
            @RequestHeader(value = "Authorization", required = false) String authHeader,
            jakarta.servlet.http.HttpServletResponse servletResponse) {
        servletResponse.setHeader(org.springframework.http.HttpHeaders.CACHE_CONTROL,
            "no-cache, no-store, max-age=0, must-revalidate, no-transform");
        servletResponse.setHeader("X-Accel-Buffering", "no");
        return chatApplicationService.send(request, authHeader);
    }

    /**
     * 用户主动停止一轮进行中的生成（前端「停止」按钮），或精准停止单个子 agent（子 agent 卡片上的「终止」按钮）。
     *
     * <p>生成与 SSE 连接解耦后，客户端断开不会终止生成；仅通过本接口显式停止。
     * 终止时已生成的半成品内容会兜底落库并标注"已手动停止"。</p>
     *
     * @param sessionId 会话 id
     * @param agentId   子 agent id（可选）；传了只停该子 agent（事件流发 agent 卡片终止态），
     *                  不传则停整轮并联动停掉该会话全部运行中的子 agent
     * @return true=找到并终止;false=没有进行中的生成(或非本人发起)/子 agent 已结束
     */
    @PostMapping("/stop")
    public boolean stop(
            @RequestParam(name = "session_id") @Size(max = 100) String sessionId,
            @RequestParam(name = "agent_id", required = false) @Size(max = 64) String agentId) {
        if (agentId != null && !agentId.isBlank()) {
            return chatApplicationService.stopSubagent(sessionId, agentId);
        }
        return chatApplicationService.stopGeneration(sessionId);
    }

    @GetMapping("/history")
    public List<ChatHistoryVo> history(
            @RequestParam(name = "session_id") @Size(max = 100) String sessionId,
            @RequestParam(name = "limit", defaultValue = "50") @Positive @Max(200) Integer limit) {
        return chatApplicationService.history(sessionId, limit).stream()
            .map(ChatHistoryVo::from)
            .toList();
    }

    @GetMapping("/sessions")
    public com.aitdc.vo.SessionPageVo sessions(
            @RequestParam(name = "page_num", defaultValue = "1") @Positive Integer pageNum,
            @RequestParam(name = "page_size", defaultValue = "20") @Positive @Max(100) Integer pageSize,
            @RequestParam(name = "keyword", required = false) @Size(max = 100) String keyword) {
        return chatApplicationService.sessions(pageNum, pageSize, keyword);
    }

    /**
     * 查询当前用户正在进行的生成列表（历史抽屉「生成中」转圈 + 完成检测轮询）。
     *
     * <p>数据来自后端内存注册表（按登录用户过滤）；刷新页面后前端据此恢复生成中标识，
     * 并以「上一轮在列表、这一轮消失」判定某会话已后台跑完，联动未读红点与完成提醒。</p>
     */
    @GetMapping("/active-generations")
    public java.util.List<com.aitdc.vo.ActiveGenerationVo> activeGenerations() {
        return chatApplicationService.listActiveGenerations();
    }

    /**
     * 上报会话已读水位（前端每次打开会话时调用）。
     *
     * <p>水位存 Redis（按用户隔离，90 天过期），服务端持久化：刷新页面后
     * 会话分页列表仍能据此返回准确的 unread 标记。</p>
     */
    @PostMapping("/sessions/{sessionId}/read")
    public void markSessionRead(@PathVariable @Size(max = 100) String sessionId) {
        chatApplicationService.markSessionRead(sessionId);
    }

    /**
     * 定位某会话在历史分页列表中的页码（按最近活跃时间倒序）。
     *
     * <p>前端打开历史抽屉时先调本接口得到当前会话所在页，再按页加载，
     * 避免总是回到第 1 页。会话不存在（本地新建未发消息）时返回第 1 页。
     */
    @GetMapping("/sessions/locate")
    public com.aitdc.vo.SessionLocateVo locateSession(
            @RequestParam(name = "session_id") @Size(max = 100) String sessionId,
            @RequestParam(name = "page_size", defaultValue = "20") @Positive @Max(100) Integer pageSize) {
        return chatApplicationService.locateSession(sessionId, pageSize);
    }

    @DeleteMapping("/sessions/{sessionId}")
    public void clearSession(
            @PathVariable @Size(max = 100) String sessionId) {
        chatApplicationService.clearSession(sessionId);
    }

    /**
     * 查询会话事件轨迹（调试用）。
     *
     * <p>返回一次会话所有 turn 的关键运行事件：
     * turn_started / message_user / rag_retrieval / tool_call / tool_result /
     * assistant_message / turn_finished / history_compaction。
     * 供前端调试面板按 turn_id 分组展示完整链路。</p>
     *
     * @param sessionId 会话 id
     * @param limit     最大返回条数，默认 200
     */
    @GetMapping("/trace/{sessionId}")
    public List<SessionTraceVo> trace(
            @PathVariable @Size(max = 100) String sessionId,
            @RequestParam(name = "limit", defaultValue = "200") @Positive @Max(200) Integer limit) {
        return chatApplicationService.trace(sessionId, limit).stream()
            .map(SessionTraceVo::from)
            .toList();
    }

    /**
     * 按 turnId 重放某次 turn，对比新旧回答差异。
     *
     * <p>用途：
     * <ul>
     *   <li>排障：用户反馈"刚才那次回答不对"，直接 replay 看 LLM 是不是稳定输出</li>
     *   <li>评测：对比"同输入不同 preset"下的输出差异（presetOverride）</li>
     *   <li>回归：改 prompt/工具后看同输入是否还能产生相同输出</li>
     * </ul>
     *
     * <p>注意：重放不会写 chat_history，也不会写新的事件流，避免污染原会话。
     * 新生成的 replayTurnId 是临时的，不入库。</p>
     *
     * @param request 重放请求（turnId 必填，presetOverride 可选）
     * @return 重放结果；若 turnId 不存在返回 404
     */
    @PostMapping("/replay")
    public ResponseEntity<TurnReplayResultVo> replay(@Valid @RequestBody TurnReplayRequest request) {
        TurnReplayResultVo result = turnReplayService.replay(request.turnId(), request.presetOverride());
        if (result == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(result);
    }

    /**
     * 会话 fork：从已有会话分叉出新会话，保留最新 N 条历史。
     *
     * <p>用途：
     * <ul>
     *   <li>假设性追问：从某次对话分叉，探索不同方向</li>
     *   <li>对比实验：同一上下文下跑不同 preset/工具，看输出差异</li>
     *   <li>回滚重试：回到 N 轮前重新开始</li>
     * </ul>
     *
     * <p>注意：fork 不复制事件流，新会话的事件从 fork 那一刻起独立写入。
     *
     * @param request fork 请求（sourceSessionId 必填，keepCount 可选默认 10，targetSessionId 可选）
     * @return fork 结果，含新会话 id 与实际复制行数
     */
    @PostMapping("/fork")
    public SessionForkResultVo fork(@Valid @RequestBody SessionForkRequest request) {
        return chatApplicationService.forkSession(request.sourceSessionId(), request.keepCount(), request.targetSessionId());
    }

    /**
     * 查询会话上下文用量（前端「上下文管理 Drawer」展示）。
     *
     * @param sessionId 会话 id
     * @param model     当前模型名（决定上下文窗口；默认用 DeepSeek V4-Flash）
     */
    @GetMapping("/context/usage")
    public com.aitdc.vo.ContextUsageVo contextUsage(
            @RequestParam(name = "session_id") @Size(max = 100) String sessionId,
            @RequestParam(name = "model", required = false) @Size(max = 100) String model) {
        return chatApplicationService.getContextUsage(sessionId, model);
    }

    /**
     * 手动压缩会话上下文（前端「上下文管理 Drawer」压缩按钮触发）。
     *
     * <p>忽略 token 预算/条数触发判断，立即把前 N 条历史压成摘要并保留最近原文。</p>
     */
    @PostMapping("/context/compact")
    public com.aitdc.vo.CompactionResultVo compactContext(
            @RequestParam(name = "session_id") @Size(max = 100) String sessionId,
            @RequestParam(name = "model", required = false) @Size(max = 100) String model) {
        return chatApplicationService.manualCompact(sessionId, model);
    }
}
