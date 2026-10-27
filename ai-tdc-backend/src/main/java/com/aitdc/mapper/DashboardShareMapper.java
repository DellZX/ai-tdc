package com.aitdc.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Param;

import com.aitdc.config.datasource.AiTdcDataSource;
import com.aitdc.model.DashboardShare;

/**
 * 看板分享 Mapper（ai_td_dashboard_share，PostgreSQL）。
 *
 * @author ai-tdc
 * @date 2026-10-26
 */
@AiTdcDataSource
public interface DashboardShareMapper {

    /** 插入分享记录（dashboard_id+target 唯一，冲突跳过，幂等） */
    int insert(DashboardShare share);

    /** 某看板的分享清单（含审计字段） */
    List<DashboardShare> selectByDashboard(@Param("dashboardId") Long dashboardId);

    /** 删除单条分享（按分享记录 id + 看板 id 定位，owner 校验由 Service 层完成） */
    int deleteById(@Param("id") Long id, @Param("dashboardId") Long dashboardId);

    /**
     * 分享给某用户的看板 id 列表（"分享给我的"入口）。
     * groupIds 为用户可见部门 id 集合（含所在部门向上链路），空集合时只匹配 user 维度。
     */
    List<Long> selectSharedDashboardIds(@Param("userId") Long userId,
                                        @Param("groupIds") List<Long> groupIds);
}
