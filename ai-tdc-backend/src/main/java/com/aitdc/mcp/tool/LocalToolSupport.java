package com.aitdc.mcp.tool;

import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aitdc.service.mcp.McpToolLogService;

/**
 * 本地工具（不依赖 center-data HTTP 的）公共基类。
 *
 * <p>供数据沙箱 / 定时任务等纯本地能力复用调用日志记录，避免在每个工具类里重复
 * 写"记录开始/结束时间、成功/失败、耗时"的逻辑。</p>
 *
 * @author ai-tdc
 * @date 2026-09-04
 */
public abstract class LocalToolSupport {

    protected final Logger log = LoggerFactory.getLogger(getClass());

    protected final McpToolLogService mcpToolLogService;

    protected LocalToolSupport(McpToolLogService mcpToolLogService) {
        this.mcpToolLogService = mcpToolLogService;
    }

    /**
     * 执行工具并记录调用日志；日志失败不影响工具结果。
     */
    protected String run(String toolName, String input, Supplier<String> action) {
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

    private void safeLog(String toolName, String input, String output,
                         String status, long costMs, String errorMsg) {
        try {
            mcpToolLogService.log(toolName, input, output, status, costMs, "LocalTool", errorMsg);
        } catch (RuntimeException e) {
            log.warn("记录工具调用日志失败: toolName={}, error={}", toolName, e.getMessage());
        }
    }
}