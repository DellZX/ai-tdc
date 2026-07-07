package com.aitdc.mapper;

import java.util.List;

import com.aitdc.config.datasource.AiTdcDataSource;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.aitdc.model.MusicHistory;

/**
 * 音乐生成历史记录 Mapper。
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Mapper
@AiTdcDataSource
public interface MusicHistoryMapper {

    /**
     * 插入一条音乐生成历史记录。
     */
    int insert(MusicHistory record);

    /**
     * 根据 task_id 更新状态和音频 URL。
     */
    int updateStatusByTaskId(@Param("taskId") String taskId,
                             @Param("status") String status,
                             @Param("audioUrl") String audioUrl);

    /**
     * 分页查询历史记录（按创建时间倒序）。
     */
    List<MusicHistory> selectList(@Param("offset") int offset, @Param("pageSize") int pageSize);

    /**
     * 查询总记录数。
     */
    long countAll();
}
