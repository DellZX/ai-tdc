package com.aitdc.mapper;

import java.time.LocalDateTime;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.aitdc.config.datasource.AiTdcDataSource;
import com.aitdc.vo.ToolTraceStat;
import com.aitdc.model.McpToolLog;

/**
 * MCP 工具调用日志 Mapper。
 *
 * @author ai-tdc
 * @date 2026-07-06
 */
@Mapper
@AiTdcDataSource
public interface McpToolLogMapper {

    /**
     * 插入一条工具调用日志。
     */
    int insert(McpToolLog record);

    /**
     * 分页查询工具调用日志（按创建时间倒序）。
     */
    List<McpToolLog> selectList(@Param("offset") int offset, @Param("pageSize") int pageSize);

    /**
     * 查询总记录数。
     */
    long countAll();

    /**
     * 按工具名称查询调用日志。
     */
    List<McpToolLog> selectByToolName(@Param("toolName") String toolName,
                                      @Param("offset") int offset,
                                      @Param("pageSize") int pageSize);

    /**
     * 按轮次查询该 turn 内全部工具调用的完整入参/出参（依据绑定，供证据核对）。
     */
    List<McpToolLog> selectByTurnId(@Param("turnId") String turnId);

    /**
     * 按工具名称查询调用日志总数。
     *
     * <p>与 {@link #selectByToolName} 的过滤条件（tool_name + is_deleted）同口径,
     * 用于该分页查询的 count。</p>
     */
    long countByToolName(@Param("toolName") String toolName);

    /**
     * 按时间窗口聚合工具调用统计：调用数、失败数、平均/最大耗时、P95 耗时、参数缺失率。
     *
     * <p>时间窗口为半开区间 {@code [startTime, endTime)}。</p>
     *
     * @param startTime 开始时间（含）
     * @param endTime   结束时间（不含）
     * @return 按 tool_name 聚合的统计列表，按 total_calls 倒序
     */
    List<ToolTraceStat> selectToolStats(@Param("startTime") LocalDateTime startTime,
                                        @Param("endTime") LocalDateTime endTime);

    /**
     * 按会话 id 集合聚合工具调用统计（用户画像提炼用：把工具轨迹归到具体用户）。
     *
     * <p>工具日志表无 user_id，通过对话 session 关联，由 Service 层先查用户会话再传入。</p>
     *
     * @param sessionIds 会话 id 集合（非空，调用方负责判空）
     * @return 按 tool_name 聚合的统计列表，按 total_calls 倒序
     */
    List<ToolTraceStat> selectToolStatsBySessions(@Param("sessionIds") List<String> sessionIds);

    /**
     * 按会话 id 集合查询轻量工具调用记录（仅 session_id/tool_name/status/created_at，
     * 不含入参出参大字段），供自省报告把工具调用归属到具体问题。
     *
     * @param sessionIds 会话 id 集合（非空，调用方负责判空）
     * @return 按创建时间升序的记录列表（其他字段为 null）
     */
    List<McpToolLog> selectToolCallsBySessions(@Param("sessionIds") List<String> sessionIds);
}
