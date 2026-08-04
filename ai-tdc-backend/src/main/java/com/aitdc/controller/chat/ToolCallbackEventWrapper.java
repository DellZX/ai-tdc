package com.aitdc.controller.chat;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import com.aitdc.context.AuthContextHolder;
import com.aitdc.model.ToolCallRecord;
import com.fasterxml.jackson.databind.ObjectMapper;

import reactor.core.publisher.Sinks;

/**
 * 工具调用事件包装器。
 *
 * <p>包装原始 ToolCallback，在调用前后向 SSE sink 推送事件，
 * 同时收集工具调用记录到内部列表，供历史保存使用。
 *
 * @author ai-tdc
 * @date 2026-08-03
 */
public class ToolCallbackEventWrapper implements ToolCallback {

    private static final Logger log = LoggerFactory.getLogger(ToolCallbackEventWrapper.class);

    private final ToolCallback delegate;
    private final Sinks.Many<String> sink;
    private final ObjectMapper objectMapper;
    private final String bearerToken;
    private final String userEmail;

    /** 收集本次会话中所有工具调用记录（线程安全，因为 Spring AI 串行调用工具） */
    private final List<ToolCallRecord> toolCallRecords = new ArrayList<>();

    public ToolCallbackEventWrapper(ToolCallback delegate, Sinks.Many<String> sink,
                                     ObjectMapper objectMapper, String bearerToken, String userEmail) {
        this.delegate = delegate;
        this.sink = sink;
        this.objectMapper = objectMapper;
        this.bearerToken = bearerToken;
        this.userEmail = userEmail;
    }

    /**
     * 获取本次会话收集到的所有工具调用记录。
     */
    public List<ToolCallRecord> getToolCallRecords() {
        return toolCallRecords;
    }

    @Override
    public ToolDefinition getToolDefinition() {
        return delegate.getToolDefinition();
    }

    @Override
    public String call(String toolInput) {
        String toolName = getToolDefinition().name();
        log.info("Tool called: {}, input: {}", toolName, toolInput);

        // 推送 running 事件
        emitEvent(toolName, "running", toolInput, null);

        ToolCallRecord record = new ToolCallRecord();
        record.setName(toolName);
        record.setArgs(toolInput);
        record.setStatus("running");

        try {
            // 恢复用户上下文（AuthContextHolder 在异步线程中可能丢失）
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
            String summary = result != null && result.length() > 500
                ? result.substring(0, 500) + "..."
                : result;

            log.info("Tool result: {}, status: success, length: {}",
                toolName, result != null ? result.length() : 0);

            // 更新记录为成功状态
            record.setResult(summary);
            record.setStatus("success");
            toolCallRecords.add(record);

            // 推送 success 事件
            emitEvent(toolName, "success", null, summary);
            return result;
        } catch (RuntimeException e) {
            log.error("Tool error: {}, error: {}", toolName, e.getMessage(), e);
            String errorMsg = e.getMessage() != null ? e.getMessage() : "未知错误";

            // 更新记录为失败状态
            record.setResult(errorMsg);
            record.setStatus("error");
            toolCallRecords.add(record);

            emitEvent(toolName, "error", null, errorMsg);
            return "{\"error\": \"" + errorMsg.replace("\"", "'") + "\"}";
        } finally {
            AuthContextHolder.clear();
        }
    }

    /**
     * 向 SSE sink 推送工具调用事件（前端用于实时展示工具调用状态）。
     */
    private void emitEvent(String toolName, String status, String args, String result) {
        try {
            var event = objectMapper.createObjectNode();
            event.put("tool_name", toolName);
            event.put("status", status);
            if (args != null) {
                event.put("args", args);
            }
            if (result != null) {
                event.put("result", result);
            }
            String json = objectMapper.writeValueAsString(event);
            sink.tryEmitNext("tool_call:" + json);
        } catch (Exception ignored) {
            // 事件推送失败不影响工具调用主流程
        }
    }
}
