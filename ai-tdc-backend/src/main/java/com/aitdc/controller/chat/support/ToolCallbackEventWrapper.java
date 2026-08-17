package com.aitdc.controller.chat.support;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.ToolCallback;

import com.aitdc.context.AuthContextHolder;
import com.aitdc.model.ToolCallRecord;
import com.aitdc.service.chat.SessionEventService;
import com.aitdc.service.mcp.McpToolLogService;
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
    private final SessionEventService sessionEventService;
    private final McpToolLogService mcpToolLogService;
    private final String sessionId;
    private final String turnId;
    private final String bearerToken;
    private final String userEmail;
    private final Integer userId;
    private final List<ToolCallRecord> records = new ArrayList<>();

    public ToolCallbackEventWrapper(ToolCallback delegate, Sinks.Many<String> sink,
                                    ObjectMapper objectMapper, SessionEventService sessionEventService,
                                    McpToolLogService mcpToolLogService, String sessionId, String turnId,
                                    String bearerToken, String userEmail,
                                    Integer userId) {
        this.delegate = delegate;
        this.sink = sink;
        this.objectMapper = objectMapper;
        this.sessionEventService = sessionEventService;
        this.mcpToolLogService = mcpToolLogService;
        this.sessionId = sessionId;
        this.turnId = turnId;
        this.bearerToken = bearerToken;
        this.userEmail = userEmail;
        this.userId = userId;
    }

    @Override
    public ToolDefinition getToolDefinition() {
        return delegate.getToolDefinition();
    }

    @Override
    public String call(String toolInput) {
        String toolName = getToolDefinition().name();
        long startedAt = System.currentTimeMillis();
        log.info("Tool called: {}, input: {}", toolName, toolInput);
        sessionEventService.logToolCall(sessionId, turnId, userId, toolName, toolInput);
        emitEvent(toolName, "running", toolInput, null);
        try {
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
            long durationMs = System.currentTimeMillis() - startedAt;
            log.info("Tool result: {}, status: success, length: {}",
                toolName, result != null ? result.length() : 0);
            emitEvent(toolName, "success", null, summary);
            addRecord(toolName, toolInput, summary, "success", durationMs);
            logToolTrace(toolName, toolInput, summary, "success", durationMs, null);
            sessionEventService.logToolResult(
                sessionId,
                turnId,
                userId,
                toolName,
                "success",
                summary,
                durationMs,
                null
            );
            return result;
        } catch (RuntimeException e) {
            log.error("Tool error: {}, error: {}", toolName, e.getMessage(), e);
            String errorMsg = e.getMessage() != null ? e.getMessage() : "未知错误";
            long durationMs = System.currentTimeMillis() - startedAt;
            emitEvent(toolName, "error", null, errorMsg);
            addRecord(toolName, toolInput, errorMsg, "error", durationMs);
            logToolTrace(toolName, toolInput, errorMsg, "error", durationMs, errorMsg);
            sessionEventService.logToolResult(
                sessionId,
                turnId,
                userId,
                toolName,
                "error",
                errorMsg,
                durationMs,
                errorMsg
            );
            return "{\"error\": \"" + errorMsg.replace("\"", "'") + "\"}";
        } finally {
            AuthContextHolder.clear();
        }
    }

    public List<ToolCallRecord> getToolCallRecords() {
        return records;
    }

    private void addRecord(String name, String args, String result, String status, long durationMs) {
        ToolCallRecord record = new ToolCallRecord();
        record.setName(name);
        record.setArgs(args);
        record.setResult(result);
        record.setStatus(status);
        record.setDurationMs(durationMs);
        records.add(record);
    }

    private void logToolTrace(String toolName, String toolInput, String outputResult,
                              String status, long durationMs, String errorMessage) {
        String caller = userEmail != null ? userEmail : (userId == null ? null : String.valueOf(userId));
        mcpToolLogService.log(toolName, toolInput, outputResult, status, durationMs, caller, errorMessage);
    }

    private void emitEvent(String toolName, String status, String args, String result) {
        if (sink == null) {
            return;
        }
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
