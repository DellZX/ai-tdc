package com.aitdc.service.chat;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aitdc.model.ContentSegment;
import com.aitdc.model.SubagentRecord;
import com.aitdc.model.TodoRecord;
import com.aitdc.model.ToolCallRecord;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 一轮回复的时间线记录仪：按事件到达顺序把 SSE 流还原成"文本/工具/子agent"段落序列。
 *
 * <p>挂在 send() 返回的 Flux 上（doOnNext 旁路消费），所有下发前端的载荷都会流经
 * {@link #feed(String)}，在此还原段落顺序并随消息落库（content.segments）。
 * 前端历史回放按 segments 交错渲染，与实时流式看到的版式完全一致。
 *
 * <p>合并规则与前端 store 一致：
 * <ul>
 *   <li>文本：延续末尾文本段，工具/子agent事件后新开一段</li>
 *   <li>主 agent 工具：相邻调用并入同一 tools 段；running→success 属于同一次调用的两帧，按"同名 running"原地更新</li>
 *   <li>子 agent：start 建卡（延续末尾 agents 段），finish 全局定位更新；其工具调用按 agent_id 归卡</li>
 * </ul>
 *
 * <p>线程说明：SSE 载荷来自模型流与工具执行线程，tryEmitNext 本身串行化发送，
 * feed 不做额外加锁；落库发生在流收尾（handleCompletion/handleError/stopGeneration）之后，
 * 读到的是完整时间线。
 *
 * @author ai-tdc
 * @date 2026-10-12
 */
public class TurnTimelineBuilder {

    private static final Logger log = LoggerFactory.getLogger(TurnTimelineBuilder.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String TOOL_CALL_PREFIX = "tool_call:";
    private static final String AGENT_PREFIX = "agent:";
    private static final String TODO_PREFIX = "todo:";

    private static final String TYPE_TEXT = "text";
    private static final String TYPE_TOOLS = "tools";
    private static final String TYPE_AGENTS = "agents";
    private static final String TYPE_TODOS = "todos";

    private final List<ContentSegment> segments = new ArrayList<>();

    /** 取当前时间线副本（纯文本回复返回 null，保持旧结构不膨胀） */
    public List<ContentSegment> build() {
        boolean hasBlocks = segments.stream().anyMatch(s -> !TYPE_TEXT.equals(s.getType()));
        return hasBlocks ? new ArrayList<>(segments) : null;
    }

    /** 消费一条 SSE 载荷：按前缀分流到文本/工具/子agent处理，控制帧（[DONE]/[PING]/错误/提醒）忽略 */
    public void feed(String payload) {
        if (payload == null || payload.isEmpty()
                || "[DONE]".equals(payload) || "[PING]".equals(payload)
                || payload.startsWith("conversation_too_long:") || payload.startsWith("error:")) {
            return;
        }
        if (payload.startsWith(TOOL_CALL_PREFIX)) {
            onToolCallJson(payload.substring(TOOL_CALL_PREFIX.length()));
            return;
        }
        if (payload.startsWith(AGENT_PREFIX)) {
            onAgentJson(payload.substring(AGENT_PREFIX.length()));
            return;
        }
        if (payload.startsWith(TODO_PREFIX)) {
            onTodoJson(payload.substring(TODO_PREFIX.length()));
            return;
        }
        appendText(payload);
    }

    /** 追加正文（供落库前的兜底文案同步：结论收敛提示、截断提示等未走 SSE 的文本） */
    public void appendText(String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        ContentSegment last = lastSegment();
        if (last != null && TYPE_TEXT.equals(last.getType())) {
            last.setText(last.getText() + text);
            return;
        }
        ContentSegment seg = new ContentSegment(TYPE_TEXT);
        seg.setText(text);
        segments.add(seg);
    }

    // ======================== 事件处理 ========================

    /** 解析 tool_call: 事件：带 agent_id 归入对应子 agent，否则并入主 agent 工具段 */
    private void onToolCallJson(String json) {
        try {
            JsonNode node = MAPPER.readTree(json);
            ToolCallRecord record = parseToolCall(node);
            if (record == null) {
                return;
            }
            String agentId = textOf(node, "agent_id");
            if (agentId != null) {
                mergeSubagentTool(agentId, record);
            } else {
                mergeMainTool(record);
            }
        } catch (Exception e) {
            // 事件解析失败忽略该帧，不影响主流程
            log.debug("timeline parse tool_call event failed, ignored: {}", e.getMessage());
        }
    }

    /** 解析 agent: 事件：start 建卡 / finish 更新，均全局定位卡片 */
    private void onAgentJson(String json) {
        try {
            JsonNode node = MAPPER.readTree(json);
            String agentId = textOf(node, "agent_id");
            String status = textOf(node, "status");
            if (agentId == null || status == null) {
                return;
            }
            SubagentRecord card = findSubagent(agentId);
            if (card != null) {
                card.setStatus(status);
                if (node.hasNonNull("objective")) {
                    card.setObjective(node.get("objective").asText());
                }
                if (node.hasNonNull("summary")) {
                    card.setSummary(node.get("summary").asText());
                }
                return;
            }
            // 无卡先收到事件：start 建卡，finish 不建卡（缺目标信息，渲染无意义）
            if (!"start".equals(textOf(node, "event"))) {
                return;
            }
            card = new SubagentRecord();
            card.setAgentId(agentId);
            card.setAgentName(textOf(node, "agent_name") != null ? textOf(node, "agent_name") : agentId);
            card.setObjective(node.hasNonNull("objective") ? node.get("objective").asText() : null);
            card.setStatus(status);
            card.setSummary(node.hasNonNull("summary") ? node.get("summary").asText() : null);
            card.setToolCalls(new ArrayList<>());
            appendToAgentsSegment(card);
        } catch (Exception e) {
            // 事件解析失败忽略该帧，不影响主流程
            log.debug("timeline parse agent event failed, ignored: {}", e.getMessage());
        }
    }

    /**
     * 解析 todo: 事件：todo_write 全量覆写即整组快照替换。
     * 同一轮多次覆写只保留最后一份快照：已有 todos 段原地更新（卡片位置跟随首次写入），
     * 没有则新开一段。
     */
    private void onTodoJson(String json) {
        try {
            JsonNode node = MAPPER.readTree(json);
            JsonNode items = node.get("todos");
            if (items == null || !items.isArray() || items.isEmpty()) {
                return;
            }
            List<TodoRecord> todos = new ArrayList<>(items.size());
            for (JsonNode item : items) {
                String content = textOf(item, "content");
                String status = textOf(item, "status");
                if (content != null && status != null) {
                    todos.add(new TodoRecord(content, status));
                }
            }
            if (todos.isEmpty()) {
                return;
            }
            for (int i = segments.size() - 1; i >= 0; i--) {
                ContentSegment seg = segments.get(i);
                if (TYPE_TODOS.equals(seg.getType())) {
                    seg.setTodos(todos);
                    return;
                }
            }
            ContentSegment seg = new ContentSegment(TYPE_TODOS);
            seg.setTodos(todos);
            segments.add(seg);
        } catch (Exception e) {
            // 事件解析失败忽略该帧，不影响主流程
            log.debug("timeline parse todo event failed, ignored: {}", e.getMessage());
        }
    }

    /** 主 agent 工具并入时间线：延续末尾 tools 段（同名 running 原地更新），否则新开一段 */
    private void mergeMainTool(ToolCallRecord record) {
        ContentSegment last = lastSegment();
        if (last != null && TYPE_TOOLS.equals(last.getType())) {
            List<ToolCallRecord> calls = last.getToolCalls();
            ToolCallRecord running = findRunning(calls, record.getName());
            if (running != null) {
                copyInto(record, running);
                return;
            }
            calls.add(record);
            return;
        }
        ContentSegment seg = new ContentSegment(TYPE_TOOLS);
        List<ToolCallRecord> calls = new ArrayList<>();
        calls.add(record);
        seg.setToolCalls(calls);
        segments.add(seg);
    }

    /** 子 agent 工具并入其卡片工具链（卡片尚未建立时丢弃，与前端归卡行为一致） */
    private void mergeSubagentTool(String agentId, ToolCallRecord record) {
        SubagentRecord card = findSubagent(agentId);
        if (card == null) {
            return;
        }
        if (card.getToolCalls() == null) {
            card.setToolCalls(new ArrayList<>());
        }
        ToolCallRecord running = findRunning(card.getToolCalls(), record.getName());
        if (running != null) {
            copyInto(record, running);
            return;
        }
        card.getToolCalls().add(record);
    }

    /** 子 agent 卡片追加到末尾 agents 段（无则新开一段） */
    private void appendToAgentsSegment(SubagentRecord card) {
        ContentSegment last = lastSegment();
        if (last != null && TYPE_AGENTS.equals(last.getType())) {
            last.getSubagents().add(card);
            return;
        }
        ContentSegment seg = new ContentSegment(TYPE_AGENTS);
        List<SubagentRecord> cards = new ArrayList<>();
        cards.add(card);
        seg.setSubagents(cards);
        segments.add(seg);
    }

    // ======================== 内部工具 ========================

    private ContentSegment lastSegment() {
        return segments.isEmpty() ? null : segments.get(segments.size() - 1);
    }

    /** 找 running 态同名调用（两帧合一：running 帧先建，success/error 帧原地覆盖） */
    private ToolCallRecord findRunning(List<ToolCallRecord> calls, String name) {
        if (calls == null) {
            return null;
        }
        for (int i = calls.size() - 1; i >= 0; i--) {
            ToolCallRecord call = calls.get(i);
            if ("running".equals(call.getStatus()) && call.getName() != null && call.getName().equals(name)) {
                return call;
            }
        }
        return null;
    }

    /** 用后帧覆盖前帧字段（args/result/status/durationMs 以完成帧为准） */
    private void copyInto(ToolCallRecord from, ToolCallRecord to) {
        to.setArgs(from.getArgs());
        to.setResult(from.getResult());
        to.setStatus(from.getStatus());
        to.setDurationMs(from.getDurationMs());
    }

    /** 全局定位子 agent 卡片（start 与 finish 之间可能隔着正文，跨段查找） */
    private SubagentRecord findSubagent(String agentId) {
        for (ContentSegment seg : segments) {
            if (TYPE_AGENTS.equals(seg.getType()) && seg.getSubagents() != null) {
                for (SubagentRecord card : seg.getSubagents()) {
                    if (agentId.equals(card.getAgentId())) {
                        return card;
                    }
                }
            }
        }
        return null;
    }

    private ToolCallRecord parseToolCall(JsonNode node) {
        String name = textOf(node, "tool_name");
        String status = textOf(node, "status");
        if (name == null || status == null) {
            return null;
        }
        ToolCallRecord record = new ToolCallRecord();
        record.setName(name);
        record.setStatus(status);
        record.setArgs(node.hasNonNull("args") ? node.get("args").asText() : null);
        record.setResult(node.hasNonNull("result") ? node.get("result").asText() : null);
        return record;
    }

    private static String textOf(JsonNode node, String field) {
        return node.hasNonNull(field) ? node.get(field).asText() : null;
    }
}
