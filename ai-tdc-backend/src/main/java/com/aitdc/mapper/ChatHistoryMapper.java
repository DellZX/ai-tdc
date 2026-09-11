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
     * 统计某会话中指定角色的消息条数（带用户鉴权）。
     *
     * <p>用于判断会话轮数（role=user 计数）是否达到提醒阈值。</p>
     */
    int countBySessionAndRole(@Param("sessionId") String sessionId,
                              @Param("userId") Integer userId,
                              @Param("role") String role);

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
     * 分页查询用户的会话（去重，每个会话取第一条消息作为标题，按最近消息时间倒序）。
     *
     * @param keyword 搜索关键词，非空时只返回会话内任意消息内容命中的会话
     */
    List<ChatHistory> listUserSessions(@Param("userId") Integer userId,
                                        @Param("offset") int offset,
                                        @Param("pageSize") int pageSize,
                                        @Param("keyword") String keyword);

    /**
     * 统计用户的会话总数（与 listUserSessions 过滤口径一致）。
     */
    long countUserSessions(@Param("userId") Integer userId,
                           @Param("keyword") String keyword);

    /**
     * 统计按最近活跃时间倒序（last_time DESC, session_id DESC，与 listUserSessions 排序一致）
     * 排在目标会话之前的会话数，用于前端打开历史抽屉时定位当前会话所在页码。
     *
     * <p>目标会话不存在或无可见消息时计数为 0（即第 1 页）。
     */
    int countSessionsBefore(@Param("userId") Integer userId,
                            @Param("sessionId") String sessionId);

    /**
     * 会话 fork：把源会话最新 keepCount 条历史复制到目标会话。
     *
     * <p>复制规则：
     * <ul>
     *   <li>子查询按 created_at DESC, id DESC LIMIT keepCount 取最新 N 条，再外层按 ASC 排序保证写入顺序</li>
     *   <li>INSERT 时把 session_id 替换为目标 sessionId，user_id 替换为当前用户</li>
     *   <li>其余字段（role/content/model/tokens/tool_calls/metadata）原样复制</li>
     *   <li>is_deleted 强制为 0，created_at/updated_at 用 NOW()</li>
     * </ul>
     *
     * @param sourceSessionId 源会话 id
     * @param targetSessionId 目标会话 id
     * @param userId          当前用户 id（用于权限隔离，新行 user_id 写为该值）
     * @param keepCount       保留的最新 N 条历史
     * @return 实际复制的行数
     */
    int forkSession(@Param("sourceSessionId") String sourceSessionId,
                    @Param("targetSessionId") String targetSessionId,
                    @Param("userId") Integer userId,
                    @Param("keepCount") int keepCount);

    /**
     * 查询时间范围内有对话的活跃用户 id 列表（用于每日画像提炼圈定用户）。
     *
     * @param startTime 开始时间（含）
     * @param endTime   结束时间（不含）
     */
    List<Integer> selectActiveUserIds(@Param("startTime") java.time.LocalDateTime startTime,
                                      @Param("endTime") java.time.LocalDateTime endTime);

    /**
     * 查询某用户在时间范围内的全部对话（跨会话，按时间正序，用于画像提炼）。
     *
     * @param userId    用户 id
     * @param startTime 开始时间（含）
     * @param endTime   结束时间（不含）
     * @param limit     最大条数
     */
    List<ChatHistory> selectByUserAndTimeRange(@Param("userId") Integer userId,
                                               @Param("startTime") java.time.LocalDateTime startTime,
                                               @Param("endTime") java.time.LocalDateTime endTime,
                                               @Param("limit") int limit);

    /**
     * 查询时间范围内全站所有用户的对话（按时间正序，每日自省汇总输入）。
     *
     * @param startTime 开始时间（含）
     * @param endTime   结束时间（不含）
     * @param limit     最大条数
     */
    List<ChatHistory> selectByTimeRange(@Param("startTime") java.time.LocalDateTime startTime,
                                        @Param("endTime") java.time.LocalDateTime endTime,
                                        @Param("limit") int limit);

    /**
     * 统计时间范围内指定角色的消息数（每日自省统计提问量，role=user）。
     *
     * @param startTime 开始时间（含）
     * @param endTime   结束时间（不含）
     * @param role      消息角色
     */
    int countByRoleInRange(@Param("startTime") java.time.LocalDateTime startTime,
                           @Param("endTime") java.time.LocalDateTime endTime,
                           @Param("role") String role);
}
