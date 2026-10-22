package com.aitdc.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.aitdc.config.datasource.AiTdcDataSource;
import com.aitdc.model.BridgeGroup;

/**
 * AI 建群记录 Mapper，对应 ai_td_bridge_group 表（单表）。
 *
 * @author ai-tdc
 * @date 2026-10-22
 */
@Mapper
@AiTdcDataSource
public interface BridgeGroupMapper {

    int insert(BridgeGroup record);

    /** 已到提醒期（满 7 天仍存续）的群，按创建时间升序 */
    List<BridgeGroup> selectRemindDue();

    /** 已到解散期（满 10 天且已提醒）的群，按创建时间升序 */
    List<BridgeGroup> selectDissolveDue();

    /** 发出提醒后推进状态：仅从存续推进，防并发重复提醒 */
    int markReminded(@Param("id") Long id);

    /** 解散后推进终态 */
    int markDissolved(@Param("id") Long id);
}
