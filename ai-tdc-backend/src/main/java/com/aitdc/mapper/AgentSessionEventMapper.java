package com.aitdc.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.aitdc.config.datasource.AiTdcDataSource;
import com.aitdc.model.AgentSessionEvent;

/**
 * 会话事件日志 Mapper。
 */
@Mapper
@AiTdcDataSource
public interface AgentSessionEventMapper {

    /**
     * 插入一条事件日志。
     */
    int insert(AgentSessionEvent record);

    /**
     * 查询某会话最近 N 条事件。
     */
    List<AgentSessionEvent> selectBySessionId(@Param("sessionId") String sessionId,
                                              @Param("limit") int limit);

    /**
     * 按 turnId 查询全部事件（按 created_at 升序，便于按时间顺序回放）。
     *
     * <p>复用 {@code idx_agent_session_event_turn} 索引。</p>
     */
    List<AgentSessionEvent> selectByTurnId(@Param("turnId") String turnId);
}
