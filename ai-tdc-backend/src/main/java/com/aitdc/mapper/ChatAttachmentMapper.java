package com.aitdc.mapper;

import java.time.LocalDateTime;
import java.util.List;

import com.aitdc.config.datasource.AiTdcDataSource;
import com.aitdc.model.ChatAttachment;
import org.apache.ibatis.annotations.Param;

/**
 * 对话生成文档附件 Mapper（ai_td_chat_attachment，PostgreSQL）。
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@AiTdcDataSource
public interface ChatAttachmentMapper {

    /**
     * 插入附件元数据记录（id 回填到实体）。
     */
    int insert(ChatAttachment attachment);

    /**
     * 按主键查询未删除的附件记录。
     */
    ChatAttachment selectById(@Param("id") Long id);

    /**
     * 按 id 列表批量查询未删除且归属指定用户的附件（上传附件注入上下文用）。
     *
     * @param ids    附件 id 列表（非空）
     * @param userId 归属用户 id（越权 id 直接过滤）
     */
    List<ChatAttachment> selectByIds(@Param("ids") List<Long> ids,
                                     @Param("userId") Long userId);

    /**
     * 按会话查询未删除的附件(最近优先),供构建模型上下文时注入"本会话已生成附件清单"。
     *
     * @param sessionId 会话 id
     * @param userId    用户 id(下载鉴权同口径,防越权读到他人会话附件)
     * @param limit     最多返回条数
     */
    List<ChatAttachment> selectBySession(@Param("sessionId") String sessionId,
                                         @Param("userId") Long userId,
                                         @Param("limit") int limit);

    /**
     * 分批查询超期未删除的附件（清理任务用）。
     *
     * @param cutoffTime 截止时间：created_at 早于该时间的视为超期
     * @param limit      单批最大条数
     */
    List<ChatAttachment> selectExpired(@Param("cutoffTime") LocalDateTime cutoffTime,
                                       @Param("limit") int limit);

    /**
     * 按主键逻辑删除附件记录（清理任务用）。
     */
    int markDeleted(@Param("id") Long id);

    /**
     * 按会话 + 用户逻辑删除该会话全部附件（删会话联动清理，防越权误删他人附件）。
     */
    int markDeletedBySession(@Param("sessionId") String sessionId,
                             @Param("userId") Long userId);
}
