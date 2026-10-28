package com.aitdc.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.aitdc.config.datasource.AiTdcDataSource;
import com.aitdc.model.Suggestion;

/**
 * 首页建议词 Mapper，对应 ai_td_suggestion 表（单表）。
 *
 * @author ai-tdc
 * @date 2026-10-27
 */
@Mapper
@AiTdcDataSource
public interface SuggestionMapper {

    /**
     * 启用中的建议词：置顶优先（pinned_until 为 NULL 视为永久置顶），
     * 同级按 sort_order 升序、新写的靠前。
     */
    List<Suggestion> selectEnabled();

    /** 管理列表：全部未删除记录（含停用），置顶/排序规则同 selectEnabled */
    List<Suggestion> selectAll();

    Suggestion selectById(@Param("id") Long id);

    /** 按 content 查重（逻辑删除的行不算，用于新增/改名去重） */
    Suggestion selectByContent(@Param("content") String content);

    int insert(Suggestion suggestion);

    /** 全字段更新（管理端编辑） */
    int update(Suggestion suggestion);

    /** 逻辑删除 */
    int softDelete(@Param("id") Long id);
}
