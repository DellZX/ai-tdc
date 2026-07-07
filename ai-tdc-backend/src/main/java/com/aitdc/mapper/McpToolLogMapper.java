package com.aitdc.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.aitdc.config.datasource.AiTdcDataSource;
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
}
