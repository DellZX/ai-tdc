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

    /**
     * 按会话 id 集合查询纠偏拦截事件（event_type=fabrication_guard，仅取
     * session_id/event_type/created_at 三列，payload 大字段不查），供自省报告把拦截归属到具体问题。
     *
     * @param sessionIds 会话 id 集合（非空，调用方负责判空）
     * @return 按创建时间升序的事件列表（其余字段为 null）
     */
    List<AgentSessionEvent> selectGuardEventsBySessions(@Param("sessionIds") List<String> sessionIds);
}
