package com.aitdc.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Param;

import com.aitdc.config.datasource.AiTdcDataSource;
import com.aitdc.model.Dashboard;

/**
 * 自定义看板 Mapper（ai_td_dashboard，PostgreSQL）。
 *
 * @author ai-tdc
 * @date 2026-10-26
 */
@AiTdcDataSource
public interface DashboardMapper {

    /** 插入看板（id 回填到实体） */
    int insert(Dashboard dashboard);

    /** 按主键查正常状态看板（已逻辑删除的不返回） */
    Dashboard selectById(@Param("id") Long id);

    /** 某用户的看板列表（owner 视角，按更新时间倒序） */
    List<Dashboard> selectByOwner(@Param("ownerUserId") Long ownerUserId);

    /** 更新看板基础信息与布局（owner 校验由 Service 层完成，此处按 id 定位） */
    int update(Dashboard dashboard);

    /** 逻辑删除看板（仅 owner 本人可删，SQL 带 owner 条件双保险） */
    int markDeleted(@Param("id") Long id, @Param("ownerUserId") Long ownerUserId);
}
