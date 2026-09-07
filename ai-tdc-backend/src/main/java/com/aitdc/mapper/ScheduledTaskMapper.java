package com.aitdc.mapper;

import java.time.LocalDateTime;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.aitdc.config.datasource.AiTdcDataSource;
import com.aitdc.model.ScheduledTask;

/**
 * 定时任务配置 Mapper。
 *
 * @author ai-tdc
 * @date 2026-09-04
 */
@Mapper
@AiTdcDataSource
public interface ScheduledTaskMapper {

    /**
     * 插入一个定时任务配置。
     */
    int insert(ScheduledTask record);

    /**
     * 按 ID 查询定时任务。
     */
    ScheduledTask selectById(@Param("id") Long id);

    /**
     * 按状态查询定时任务（未删除）。
     */
    List<ScheduledTask> selectByStatus(@Param("status") String status);

    /**
     * 查询全部定时任务（未删除）。
     */
    List<ScheduledTask> selectAll();

    /**
     * 按归属用户查询定时任务（未删除）。
     */
    List<ScheduledTask> selectByUserId(@Param("userId") Integer userId);

    /**
     * 按 ID 与归属用户查询定时任务，用于变更前的归属校验。
     */
    ScheduledTask selectByIdAndUser(@Param("id") Long id, @Param("userId") Integer userId);

    /**
     * 更新任务启用/停用状态（仅限任务归属用户）。
     */
    int updateStatus(@Param("id") Long id, @Param("status") String status, @Param("userId") Integer userId);

    /**
     * 更新最近执行时间。
     */
    int updateLastRunAt(@Param("id") Long id, @Param("lastRunAt") LocalDateTime lastRunAt);

    /**
     * 逻辑删除定时任务（仅限任务归属用户）。
     */
    int softDelete(@Param("id") Long id, @Param("userId") Integer userId);
}