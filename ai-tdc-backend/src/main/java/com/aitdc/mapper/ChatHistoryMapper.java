package com.aitdc.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.aitdc.config.datasource.AiTdcDataSource;
import com.aitdc.model.ChatHistory;

/**
 * 对话历史记录 Mapper。
 *
 * @author ai-tdc
 * @date 2026-07-06
 */
@Mapper
@AiTdcDataSource
public interface ChatHistoryMapper {

    /**
     * 插入一条对话历史记录。
     */
    int insert(ChatHistory record);

    /**
     * 查询某会话最近 N 条历史记录（按时间正序）。
     */
    List<ChatHistory> selectBySessionId(@Param("sessionId") String sessionId,
                                        @Param("limit") int limit);

    /**
     * 查询某会话最近 N 条历史记录（按时间正序，带用户鉴权）。
     */
    List<ChatHistory> selectBySessionIdAndUser(@Param("sessionId") String sessionId,
                                                @Param("userId") Integer userId,
                                                @Param("limit") int limit);

    /**
     * 清空某会话的历史记录（逻辑删除）。
     */
    int deleteBySessionId(@Param("sessionId") String sessionId);

    /**
     * 清空当前用户可访问的某会话历史记录（逻辑删除）。
     */
    int deleteBySessionIdAndUser(@Param("sessionId") String sessionId,
                                 @Param("userId") Integer userId);

    /**
     * 查询用户的所有会话（去重，只返回 session_id 与最近一条消息时间，用于历史列表）。
     */
    List<ChatHistory> listUserSessions(@Param("userId") Integer userId,
                                        @Param("limit") int limit);
}
