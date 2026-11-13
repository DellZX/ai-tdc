package com.aitdc.service.chat;

import java.lang.reflect.Method;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.aitdc.model.TodoRecord;
import com.fasterxml.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * todoWrite 入参容错测试（2026-11-12 第 8 项改造）。
 * 覆盖模型实际会传的三种形态：标准数组 / 双重编码字符串 / 对象包装。
 *
 * @author ai-tdc
 * @date 2026-11-12
 */
class TodoServiceTodoJsonCompatibilityTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 反射调用私有 parseTodos，避免为测试开放生产方法 */
    @SuppressWarnings("unchecked")
    private List<TodoRecord> parse(String todosJson) throws Exception {
        TodoService service = new TodoService(null);
        Method method = TodoService.class.getDeclaredMethod("parseTodos", String.class);
        method.setAccessible(true);
        return (List<TodoRecord>) method.invoke(service, todosJson);
    }

    @Test
    @DisplayName("标准 JSON 数组可正常解析")
    void shouldParsePlainArray() throws Exception {
        List<TodoRecord> todos = parse(
            "[{\"content\":\"查询播放量\",\"status\":\"pending\"}]");
        assertThat(todos).hasSize(1);
        assertThat(todos.get(0).getContent()).isEqualTo("查询播放量");
    }

    @Test
    @DisplayName("双重编码字符串（数组被再次序列化）可正常解析")
    void shouldParseDoubleEncodedString() throws Exception {
        String inner = "[{\"content\":\"查询播放量\",\"status\":\"pending\"}]";
        String doubleEncoded = MAPPER.writeValueAsString(inner);
        List<TodoRecord> todos = parse(doubleEncoded);
        assertThat(todos).hasSize(1);
        assertThat(todos.get(0).getStatus()).isEqualTo("pending");
    }

    @Test
    @DisplayName("对象包装 {todos:[...]} 与 {todos_json:\"[...]\"} 均可解析")
    void shouldParseObjectWrapper() throws Exception {
        List<TodoRecord> wrappedArray = parse(
            "{\"todos\":[{\"content\":\"核对口径\",\"status\":\"in_progress\"}]}");
        assertThat(wrappedArray).hasSize(1);

        String inner = "[{\"content\":\"核对口径\",\"status\":\"in_progress\"}]";
        List<TodoRecord> wrappedString = parse(
            "{\"todos_json\":" + MAPPER.writeValueAsString(inner) + "}");
        assertThat(wrappedString).hasSize(1);
        assertThat(wrappedString.get(0).getContent()).isEqualTo("核对口径");
    }

    @Test
    @DisplayName("非法形态仍按原有语义拒绝，不静默吞掉")
    void shouldRejectInvalidShape() {
        // 反射调用会把真实异常包在 InvocationTargetException 中，断言其 cause
        assertThatThrownBy(() -> parse("{\"foo\":1}"))
            .cause()
            .hasMessageContaining("必须是非空 JSON 数组");
        assertThatThrownBy(() -> parse("not-json"))
            .cause()
            .hasMessageContaining("解析失败");
    }
}
