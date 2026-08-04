package com.aitdc.controller.chat.support;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.ToolCallback;

import com.aitdc.context.AuthContextHolder;
import com.aitdc.model.ToolCallRecord;
import com.fasterxml.jackson.databind.ObjectMapper;

import reactor.core.publisher.Sinks;

/**
 * 工具回调事件包装器：在调用工具前后发送 SSE 事件，并记录调用历史。
 *
 * @author ai-tdc
 * @date 2026-08-04
 */
public class ToolCallbackEventWrapper implements ToolCallback {

    private static final Logger log = LoggerFactory.getLogger(ToolCallbackEventWrapper.class);

    private final ToolCallback delegate;
    private final Sinks.Many<String> sink;
    private final ObjectMapper objectMapper;
    private final String bearerToken;
    private final String userEmail;
    private final List<ToolCallRecord> records = new ArrayList<>();

    public ToolCallbackEventWrapper(ToolCallback delegate, Sinks.Many<String> sink,
                                    ObjectMapper objectMapper, String bearerToken, String userEmail) {
        this.delegate = delegate;
        this.sink = sink;
        this.objectMapper = objectMapper;
        this.bearerToken = bearerToken;
        this.userEmail = userEmail;
    }

    @Override
    public ToolDefinition getToolDefinition() {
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

    public List<ToolCallRecord> getToolCallRecords() {
        return records;
    }

    private void addRecord(String name, String args, String result, String status) {
        ToolCallRecord record = new ToolCallRecord();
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
