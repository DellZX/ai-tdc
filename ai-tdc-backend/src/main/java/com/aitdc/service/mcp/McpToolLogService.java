package com.aitdc.service.mcp;

import java.time.LocalDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import com.aitdc.vo.ToolTraceStat;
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
    private final JdbcTemplate aiTdcJdbcTemplate;
    private final java.util.concurrent.atomic.AtomicBoolean turnColumnsReady =
        new java.util.concurrent.atomic.AtomicBoolean(false);

    public McpToolLogService(McpToolLogMapper mcpToolLogMapper,
                             @Qualifier("aiTdcJdbcTemplate") JdbcTemplate aiTdcJdbcTemplate) {
        this.mcpToolLogMapper = mcpToolLogMapper;
        this.aiTdcJdbcTemplate = aiTdcJdbcTemplate;
    }

    /**
     * 记录一次工具调用（完整版，含会话/轮次依据绑定）。
     *
     * @param toolName      工具名称
     * @param inputParams   输入参数 JSON
     * @param outputResult  输出结果 JSON
     * @param status        调用状态（success/failed）
     * @param durationMs    耗时毫秒
     * @param caller        调用者标识
     * @param errorMsg      错误信息（失败时）
     * @param sessionId     所属会话ID（可为 null）
     * @param turnId        所属轮次ID（可为 null）
     * @param agentId       所属子 agent id（主 agent 调用为 null）
     */
    public void log(String toolName, String inputParams, String outputResult,
                    String status, Long durationMs, String caller, String errorMsg,
                    String sessionId, String turnId, String agentId) {
        ensureTurnColumns();
        McpToolLog record = new McpToolLog();
        record.setToolName(toolName);
        record.setInputParams(inputParams);
        record.setOutputResult(outputResult);
        record.setStatus(status);
        record.setDurationMs(durationMs);
        record.setCaller(caller);
        record.setErrorMsg(errorMsg);
        record.setSessionId(sessionId);
        record.setTurnId(turnId);
        record.setAgentId(agentId);
        try {
            mcpToolLogMapper.insert(record);
        } catch (Exception error) {
            log.warn("Write mcp tool log failed: toolName={}, error={}", toolName, error.getMessage());
        }
    }

    /**
     * 记录一次工具调用（兼容重载）：无 agent 归因的调用点复用（主 agent / 非会话上下文）。
     */
    public void log(String toolName, String inputParams, String outputResult,
                    String status, Long durationMs, String caller, String errorMsg,
                    String sessionId, String turnId) {
        log(toolName, inputParams, outputResult, status, durationMs, caller, errorMsg, sessionId, turnId, null);
    }

    /**
     * 记录一次工具调用（兼容重载）：无会话/轮次上下文的旧调用点复用，忽略依据绑定。
     */
    public void log(String toolName, String inputParams, String outputResult,
                    String status, Long durationMs, String caller, String errorMsg) {
        log(toolName, inputParams, outputResult, status, durationMs, caller, errorMsg, null, null, null);
    }

    /**
     * 查询某个轮次内全部工具调用的完整入参/出参（依据绑定：供"证据核对"）。
     */
    public List<McpToolLog> listByTurnId(String turnId) {
        if (turnId == null || turnId.isBlank()) {
            return List.of();
        }
        return mcpToolLogMapper.selectByTurnId(turnId);
    }

    /**
     * 惰性自愈：为 ai_td_mcp_tool_log 补齐 session_id / turn_id / agent_id 列。
     *
     * <p>老库由旧 DDL 建成，不含这几列；此处用 ADD COLUMN IF NOT EXISTS 幂等补齐，
     * 保证写入/查询不因缺列而失败，也兼容新建库（DDL 已含列，IF NOT EXISTS 跳过）。
     * agent_id 用于主/子 agent 调用精确归因（2026-10-21 事故排查时只能靠错误文案反推）。</p>
     */
    private void ensureTurnColumns() {
        if (turnColumnsReady.get()) {
            return;
        }
        try {
            aiTdcJdbcTemplate.execute(
                "ALTER TABLE ai_td_mcp_tool_log ADD COLUMN IF NOT EXISTS session_id VARCHAR(128)");
            aiTdcJdbcTemplate.execute(
                "ALTER TABLE ai_td_mcp_tool_log ADD COLUMN IF NOT EXISTS turn_id VARCHAR(64)");
            aiTdcJdbcTemplate.execute(
                "ALTER TABLE ai_td_mcp_tool_log ADD COLUMN IF NOT EXISTS agent_id VARCHAR(32)");
            aiTdcJdbcTemplate.execute(
                "CREATE INDEX IF NOT EXISTS idx_mcp_turn ON ai_td_mcp_tool_log (turn_id)");
            turnColumnsReady.set(true);
        } catch (Exception error) {
            log.warn("Ensure mcp_tool_log turn columns failed: {}", error.getMessage());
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

    /**
     * 按时间窗口聚合工具调用统计：调用数、失败率、平均/P95 耗时、参数缺失率。
     *
     * <p>时间窗口为半开区间 {@code [startTime, endTime)}。
     * 若 startTime 为 null 则不设下界，若 endTime 为 null 则不设上界。</p>
     *
     * @param startTime 开始时间（含），可空
     * @param endTime   结束时间（不含），可空
     * @return 按 tool_name 聚合的统计列表，按 total_calls 倒序
     */
    public List<ToolTraceStat> toolStats(LocalDateTime startTime, LocalDateTime endTime) {
        LocalDateTime safeStart = startTime != null ? startTime : LocalDateTime.of(1970, 1, 1, 0, 0);
        LocalDateTime safeEnd = endTime != null ? endTime : LocalDateTime.now().plusYears(1);
        return mcpToolLogMapper.selectToolStats(safeStart, safeEnd);
    }
}
