package com.aitdc.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Param;

import com.aitdc.config.datasource.AiTdcDataSource;
import com.aitdc.model.DashboardWidget;

/**
 * 看板卡片 Mapper（ai_td_dashboard_widget，PostgreSQL）。
 *
 * @author ai-tdc
 * @date 2026-10-26
 */
@AiTdcDataSource
public interface DashboardWidgetMapper {

    /** 插入卡片（id 回填到实体） */
    int insert(DashboardWidget widget);

    /** 按主键查卡片 */
    DashboardWidget selectById(@Param("id") Long id);

    /** 某看板下全部卡片（按 id 升序，前端按 position_json 排布） */
    List<DashboardWidget> selectByDashboard(@Param("dashboardId") Long dashboardId);

    /** 多看板批量查卡片（列表页缩略图组装，一次 IN 查询防 N+1） */
    List<DashboardWidget> selectByDashboardIds(@Param("dashboardIds") List<Long> dashboardIds);

    /** 更新卡片全量可编辑字段（data_definition 变更须先过 Service 保存校验） */
    int update(DashboardWidget widget);

    /** 更新卡片网格位置（拖拽回存专用，不触碰数据定义） */
    int updatePosition(@Param("id") Long id, @Param("positionJson") String positionJson);

    /** 物理删除卡片（看板卡片无逻辑删需求，删即彻底删） */
    int deleteById(@Param("id") Long id);
}
