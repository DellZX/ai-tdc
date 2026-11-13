package com.aitdc.service.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.aitdc.mapper.ChatTodoMapper;
import com.aitdc.model.ChatTodo;
import com.aitdc.model.TodoRecord;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * AI 对话任务清单服务：单会话单清单，todo_write 全量覆写（语义对齐 Claude Code TodoWrite）。
 *
 * <p>覆写 = 旧条目逻辑删除 + 新条目整批插入；数据库只留任务痕迹，
 * 实时推送与前端渲染由工具层基于本服务返回的 {@link TodoRecord} 列表完成。</p>
 *
 * @author ai-tdc
 * @date 2026-10-30
 */
@Service
public class TodoService {

    private static final Logger log = LoggerFactory.getLogger(TodoService.class);

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 待办状态 */
    public static final String STATUS_PENDING = "pending";

    /** 进行中状态 */
    public static final String STATUS_IN_PROGRESS = "in_progress";

    /** 已完成状态 */
    public static final String STATUS_COMPLETED = "completed";

    private static final Set<String> ALLOWED_STATUS = Set.of(STATUS_PENDING, STATUS_IN_PROGRESS, STATUS_COMPLETED);

    /** 单会话清单条目上限：防模型一次生成超长清单拖慢写入与渲染 */
    private static final int MAX_TODO_ITEMS = 20;

    /** 单条任务内容长度上限（与表字段 varchar(500) 对齐） */
    private static final int MAX_CONTENT_LENGTH = 500;

    private final ChatTodoMapper todoMapper;

    public TodoService(ChatTodoMapper todoMapper) {
        this.todoMapper = todoMapper;
    }

    /**
     * 全量覆写当前会话的任务清单：解析并归一化 todosJson，旧条目逻辑删除后整批插入。
     *
     * @param sessionId 会话 id（来自 ChatContextHolder）
     * @param userId    用户 id
     * @param todosJson 待写清单 JSON 数组，形如 [{"content":"...","status":"pending"}]
     * @return 覆写后的完整清单（按 sort_no 排序）
     */
    public List<TodoRecord> writeTodos(String sessionId, Long userId, String todosJson) {
        List<TodoRecord> todos = parseTodos(todosJson);
        if (sessionId == null || userId == null) {
            throw new IllegalStateException("缺少会话上下文，无法写入任务清单");
        }
        if (todos.isEmpty()) {
            throw new IllegalArgumentException("todos_json 为空：全量覆写语义下至少保留 1 条任务");
        }

        todoMapper.markDeletedBySession(sessionId, userId);
        List<ChatTodo> entities = new ArrayList<>(todos.size());
        for (int i = 0; i < todos.size(); i++) {
            ChatTodo entity = new ChatTodo();
            entity.setSessionId(sessionId);
            entity.setUserId(userId);
            entity.setContent(todos.get(i).getContent());
            entity.setStatus(todos.get(i).getStatus());
            entity.setSortNo(i);
            entities.add(entity);
        }
        todoMapper.insertBatch(sessionId, userId, entities);
        return todos;
    }

    /**
     * 读取当前会话的任务清单（按 sort_no 升序）。
     */
    public List<TodoRecord> readTodos(String sessionId, Long userId) {
        List<TodoRecord> todos = new ArrayList<>();
        for (ChatTodo entity : todoMapper.selectBySession(sessionId, userId)) {
            todos.add(new TodoRecord(entity.getContent(), entity.getStatus()));
        }
        return todos;
    }

    /**
     * 解析并归一化 todosJson：未知状态归 pending、空内容跳过、超出上限截断、超长内容截断。
     */
    private List<TodoRecord> parseTodos(String todosJson) {
        if (!StringUtils.hasText(todosJson)) {
            throw new IllegalArgumentException("todos_json 不能为空，格式：[{\"content\":\"...\",\"status\":\"pending\"}]");
        }
        JsonNode root;
        try {
            root = normalizeTodoRoot(todosJson);
        } catch (Exception e) {
            throw new IllegalArgumentException("todos_json 解析失败，请传入合法 JSON 数组");
        }
        if (root == null || !root.isArray() || root.isEmpty()) {
            throw new IllegalArgumentException("todos_json 必须是非空 JSON 数组");
        }

        List<TodoRecord> todos = new ArrayList<>();
        for (JsonNode item : root) {
            String content = item.hasNonNull("content") ? item.get("content").asText().trim() : "";
            if (!StringUtils.hasText(content)) {
                continue;
            }
            String status = item.hasNonNull("status") ? item.get("status").asText() : STATUS_PENDING;
            todos.add(new TodoRecord(
                    content.length() > MAX_CONTENT_LENGTH ? content.substring(0, MAX_CONTENT_LENGTH) : content,
                    ALLOWED_STATUS.contains(status) ? status : STATUS_PENDING));
            if (todos.size() >= MAX_TODO_ITEMS) {
                log.info("todo_write 超过 {} 条，截断多余条目", MAX_TODO_ITEMS);
                break;
            }
        }
        return todos;
    }

    /**
     * 归一化 todos_json 的三种常见形态，提升模型入参容错：
     * 1) 标准数组：[{"content":"...","status":"pending"}]
     * 2) 双重编码字符串："[{\"content\":\"...\"}]"（模型把数组又序列化成了字符串）
     * 3) 对象包装：{"todos":[...]} 或 {"todos_json":"[...]"}
     *
     * @param todosJson 模型原始入参
     * @return 归一化后的数组节点；无法归一化时返回 null
     */
    private JsonNode normalizeTodoRoot(String todosJson) throws Exception {
        JsonNode root = MAPPER.readTree(todosJson);

        // 形态 2：最外层是字符串，继续解析一层
        if (root.isTextual()) {
            root = MAPPER.readTree(root.asText());
        }

        // 形态 3：对象包装，取 todos / todos_json 字段（字段值也可能是字符串）
        if (root.isObject()) {
            JsonNode nested = root.hasNonNull("todos") ? root.get("todos")
                : root.hasNonNull("todos_json") ? root.get("todos_json") : null;
            if (nested == null) {
                return null;
            }
            root = nested.isTextual() ? MAPPER.readTree(nested.asText()) : nested;
        }
        return root;
    }
}
