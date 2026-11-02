package com.aitdc.mcp.tool;

import java.util.List;

import com.aitdc.context.AuthContextHolder;
import com.aitdc.context.ChatContextHolder;
import com.aitdc.model.TodoRecord;
import com.aitdc.service.chat.TodoService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/**
 * 任务清单工具集：AI 在多步任务中维护一个可视化的 Todo List。
 *
 * <p>语义对齐 Claude Code TodoWrite——todo_write 每次传全量清单做覆写，
 * 状态机为 pending → in_progress → completed。写入成功后向前端推
 * {@code todo:{json}} SSE 帧，实时渲染成任务卡片。</p>
 *
 * @author ai-tdc
 * @date 2026-10-30
 */
@Component
public class TodoTools {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final TodoService todoService;

    public TodoTools(TodoService todoService) {
        this.todoService = todoService;
    }

    @Tool(description = "写入（全量覆写）当前会话的任务清单。多步任务（≥3 步）开始前先建清单，"
            + "之后每完成/开始一步就重新调用本工具更新状态，一次只允许一个 in_progress。"
            + "每次必须传完整清单（含未变化条目），未列出的条目将被删除。"
            + "参数：todos_json（必填），格式："
            + "[{\"content\":\"任务描述\",\"status\":\"pending|in_progress|completed\"}]")
    public String todoWrite(
            @ToolParam(description = "完整任务清单 JSON 数组") String todosJson) {
        String sessionId = ChatContextHolder.getSessionId();
        Long userId = AuthContextHolder.getUserId() == null ? null : AuthContextHolder.getUserId().longValue();
        List<TodoRecord> todos = todoService.writeTodos(sessionId, userId, todosJson);

        emitTodoFrame(sessionId, todos);
        return "任务清单已更新（共 " + todos.size() + " 条），前端已实时展示。请继续按清单推进，"
                + "每完成一步就调用本工具刷新状态。";
    }

    @Tool(description = "读取当前会话的任务清单。需要回顾待办进度时使用。无需参数。")
    public String todoRead() {
        String sessionId = ChatContextHolder.getSessionId();
        Long userId = AuthContextHolder.getUserId() == null ? null : AuthContextHolder.getUserId().longValue();
        List<TodoRecord> todos = todoService.readTodos(sessionId, userId);
        if (todos.isEmpty()) {
            return "当前会话暂无任务清单。多步任务（≥3 步）建议先调用 todo_write 建立。";
        }
        StringBuilder sb = new StringBuilder("当前任务清单（共 ").append(todos.size()).append(" 条）：\n");
        for (int i = 0; i < todos.size(); i++) {
            sb.append(" - ").append(todos.get(i).getStatus())
              .append("：").append(todos.get(i).getContent()).append('\n');
        }
        return sb.toString();
    }

    /**
     * 向前端推送 todo: 帧（会话内全量清单），前端实时渲染任务卡片。
     */
    private void emitTodoFrame(String sessionId, List<TodoRecord> todos) {
        var sink = ChatContextHolder.getSseSink();
        if (sink == null) {
            return;
        }
        try {
            ObjectNode payload = MAPPER.createObjectNode();
            payload.put("session_id", sessionId);
            ArrayNode items = payload.putArray("todos");
            for (TodoRecord todo : todos) {
                ObjectNode item = items.addObject();
                item.put("content", todo.getContent());
                item.put("status", todo.getStatus());
            }
            sink.tryEmitNext("todo:" + MAPPER.writeValueAsString(payload));
        } catch (Exception e) {
            // 推送失败不影响清单写入主流程
        }
    }
}
