package com.aitdc.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.aitdc.config.datasource.AiTdcDataSource;
import com.aitdc.model.FabAction;

/**
 * 悬浮球功能点配置 Mapper，对应 ai_td_fab_action 表（单表）。
 *
 * @author ai-tdc
 * @date 2026-10-21
 */
@Mapper
@AiTdcDataSource
public interface FabActionMapper {

    /** 悬浮球列表：enabled=1 且未删除，按 sort_order 升序 */
    List<FabAction> selectEnabled();

    /** 管理列表：全部未删除记录（含停用），按 sort_order 升序 */
    List<FabAction> selectAll();

    FabAction selectById(@Param("id") Long id);

    /** 校验 action_key 是否已存在（逻辑删除的行不算，用于新增/改名去重） */
    FabAction selectByKey(@Param("actionKey") String actionKey);

    int insert(FabAction action);

    /** 全字段更新（管理端编辑） */
    int update(FabAction action);

    /** 逻辑删除 */
    int softDelete(@Param("id") Long id);
}
