package com.aitdc.mcp.tool;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aitdc.client.TdcApiClient;
import com.aitdc.service.mcp.McpToolLogService;

/**
 * 所有 center-data 工具类的公共基类。
 * 提供日志记录、参数构建等通用方法，子类只需关注 @Tool 方法的业务逻辑。
 *
 * <p>URL 拼接规则：base-url 已含 /center-data 前缀（见 application-local.yml），
 * 工具方法路径用 /backend/xxx 即可。</p>
 *
 * @author ai-tdc
 * @date 2026-08-04
 */
public abstract class BaseTdcTools {

    protected final Logger log = LoggerFactory.getLogger(getClass());

    protected final TdcApiClient tdcApiClient;
    protected final McpToolLogService mcpToolLogService;

    protected BaseTdcTools(TdcApiClient tdcApiClient, McpToolLogService mcpToolLogService) {
        this.tdcApiClient = tdcApiClient;
        this.mcpToolLogService = mcpToolLogService;
    }

    /**
     * 执行 GET 请求并记录调用日志。
     */
    protected String executeGet(String toolName, String path, Map<String, String> params) {
        String input = params == null ? "" : params.toString();
        return executeWithLog(toolName, input, () -> {
            if (params == null || params.isEmpty()) {
                return tdcApiClient.get(path);
            }
            return tdcApiClient.get(path, params);
        });
    }

    /**
     * 执行 POST 请求并记录调用日志。
     */
    protected String executePost(String toolName, String path, Object body) {
        String input = body == null ? "" : body.toString();
        return executeWithLog(toolName, input, () -> tdcApiClient.post(path, body));
    }

    /**
     * 执行 PUT 请求并记录调用日志。
     */
    protected String executePut(String toolName, String path, Object body) {
        String input = body == null ? "" : body.toString();
        return executeWithLog(toolName, input, () -> tdcApiClient.put(path, body));
    }

    /**
     * 执行 DELETE 请求并记录调用日志。
     */
    protected String executeDelete(String toolName, String path) {
        return executeWithLog(toolName, path, () -> tdcApiClient.delete(path));
    }

    /**
     * 执行带 body 的 DELETE 请求并记录调用日志。
     */
    protected String executeDelete(String toolName, String path, Object body) {
        String input = body == null ? "" : body.toString();
        return executeWithLog(toolName, input, () -> tdcApiClient.delete(path, body));
    }

    /**
     * 执行工具并记录调用日志。日志记录失败不影响工具调用结果。
     */
    protected String executeWithLog(String toolName, String input, Supplier<String> action) {
        long start = System.currentTimeMillis();
        try {
            String result = action.get();
            safeLog(toolName, input, result, "success", System.currentTimeMillis() - start, null);
            return result;
        } catch (RuntimeException e) {
            safeLog(toolName, input, null, "failed", System.currentTimeMillis() - start, e.getMessage());
            throw e;
        }
    }

    /**
     * 构建参数 Map（snake_case key）。
     * 仅当 value 不为 null 时才放入，避免传输无意义参数。
     */
    protected Map<String, String> params() {
        return new HashMap<>();
    }

    /**
     * 向 params 中放入非 null 值。
     */
    protected void putIfNotNull(Map<String, String> params, String key, Object value) {
        if (value != null) {
            params.put(key, String.valueOf(value));
        }
    }

    /**
     * 安全记录工具调用日志，失败时仅打印 warn 不抛出异常。
     */
    private void safeLog(String toolName, String input, String output,
                          String status, long costMs, String errorMsg) {
        try {
            mcpToolLogService.log(toolName, input, output, status, costMs, "ChatClient", errorMsg);
        } catch (RuntimeException e) {
            log.warn("记录工具调用日志失败: toolName={}, error={}", toolName, e.getMessage());
        }
    }
}
