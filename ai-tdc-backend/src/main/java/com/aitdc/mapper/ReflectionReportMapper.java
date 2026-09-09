package com.aitdc.mapper;

import java.time.LocalDate;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.aitdc.config.datasource.AiTdcDataSource;
import com.aitdc.model.ReflectionReport;

/**
 * 每日自省报告 Mapper。
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Mapper
@AiTdcDataSource
public interface ReflectionReportMapper {

    /** 新增报告（report_date 冲突时返回 0，由调用方决定是否覆盖更新） */
    int insert(ReflectionReport record);

    /** 按报告日期查询 */
    ReflectionReport selectByDate(@Param("reportDate") LocalDate reportDate);

    /** 最近 N 天报告（新在前，管理页展示用） */
    List<ReflectionReport> selectRecent(@Param("limit") int limit);

    /** 飞书推送成功后回写标记 */
    int markFeishuSent(@Param("id") Long id);
}
