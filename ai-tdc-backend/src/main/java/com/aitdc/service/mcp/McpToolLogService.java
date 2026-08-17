package com.aitdc.service.mcp;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.aitdc.mapper.McpToolLogMapper;
import com.aitdc.model.McpToolLog;

/**
 * MCP 工具调用日志服务。
 *
 * <p>记录工具调用的名称、输入参数、输出结果、状态、耗时等信息，
 * 用于监控和分析工具使用情况。
 *
 * @author ai-tdc
 * @date 2026-07-06
 */
@Service
public class McpToolLogService {

    private static final Logger log = LoggerFactory.getLogger(McpToolLogService.class);

    private final McpToolLogMapper mcpToolLogMapper;

    public McpToolLogService(McpToolLogMapper mcpToolLogMapper) {
        this.mcpToolLogMapper = mcpToolLogMapper;
    }

    /**
     * 记录一次工具调用。
     *
     * @param toolName      工具名称
     * @param inputParams   输入参数 JSON
     * @param outputResult  输出结果 JSON
     * @param status        调用状态（success/failed）
     * @param durationMs    耗时毫秒
     * @param caller        调用者标识
     * @param errorMsg      错误信息（失败时）
     */
    public void log(String toolName, String inputParams, String outputResult,
                    String status, Long durationMs, String caller, String errorMsg) {
        McpToolLog record = new McpToolLog();
        record.setToolName(toolName);
        record.setInputParams(inputParams);
        record.setOutputResult(outputResult);
        record.setStatus(status);
        record.setDurationMs(durationMs);
        record.setCaller(caller);
        record.setErrorMsg(errorMsg);
        try {
            mcpToolLogMapper.insert(record);
        } catch (Exception error) {
            log.warn("Write mcp tool log failed: toolName={}, error={}", toolName, error.getMessage());
        }
    }

    /**
     * 分页查询工具调用日志。
     *
     * @param pageNum  页码（从1开始）
     * @param pageSize 每页大小
     * @return 日志列表
     */
    public List<McpToolLog> list(int pageNum, int pageSize) {
        int offset = (pageNum - 1) * pageSize;
        return mcpToolLogMapper.selectList(offset, pageSize);
    }

    /**
     * 按工具名称查询调用日志。
     *
     * @param toolName 工具名称
     * @param pageNum  页码
     * @param pageSize 每页大小
     * @return 日志列表
     */
    public List<McpToolLog> listByToolName(String toolName, int pageNum, int pageSize) {
        int offset = (pageNum - 1) * pageSize;
        return mcpToolLogMapper.selectByToolName(toolName, offset, pageSize);
    }

    /**
     * 查询总记录数。
     */
    public long count() {
        return mcpToolLogMapper.countAll();
    }
}
