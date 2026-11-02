package com.aitdc.mapper;

import java.util.List;

import com.aitdc.config.datasource.AiTdcDataSource;
import com.aitdc.model.ChatTodo;
import org.apache.ibatis.annotations.Param;

/**
 * AI 对话任务清单 Mapper（ai_td_chat_todo，PostgreSQL）。
 *
 * @author ai-tdc
 * @date 2026-10-30
 */
@AiTdcDataSource
public interface ChatTodoMapper {

    /**
     * 批量插入任务条目（全量覆写时按 sort_no 顺序整批写入）。
     */
    int insertBatch(@Param("sessionId") String sessionId,
                    @Param("userId") Long userId,
                    @Param("list") List<ChatTodo> todos);

    /**
     * 按会话 + 用户查询未删除的清单（按 sort_no 升序）。
     */
    List<ChatTodo> selectBySession(@Param("sessionId") String sessionId,
                                   @Param("userId") Long userId);

    /**
     * 按会话 + 用户逻辑删除全部条目（全量覆写前清场 / 删会话联动清理）。
     */
    int markDeletedBySession(@Param("sessionId") String sessionId,
                             @Param("userId") Long userId);
}
