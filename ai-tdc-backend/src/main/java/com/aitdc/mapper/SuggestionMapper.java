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
     * 用户可见的启用建议词：全局词（user_id IS NULL，过渡期兼容）+ 本人专属词（user_id=当前用户），
     * 置顶优先（pinned_until 为 NULL 视为永久置顶），同级按 sort_order 升序、新写的靠前。
     */
    List<Suggestion> selectEnabledForUser(@Param("userId") Integer userId);

    /** 管理列表：全部未删除记录（含停用与各用户专属词），置顶/排序规则同 selectEnabledForUser */
    List<Suggestion> selectAll();

    Suggestion selectById(@Param("id") Long id);

    /** 按 content 查重（任意归属，逻辑删除的行不算，用于新增/改名/生成去重） */
    Suggestion selectByContent(@Param("content") String content);

    /** 已删除词文本清单（持久化禁词黑名单：管理端删过的词不再再生） */
    List<String> selectDeletedContents();

    /** 某用户专属池未删除词总数（滚动淘汰判断是否超上限） */
    int countActiveByUserId(@Param("userId") Integer userId);

    /**
     * 某用户可被滚动淘汰的词：仅 AI 生成（source=ai）、非置顶、启用中，
     * 按 id 升序（最旧在前），曝光/点击信息在 Service 层结合 Redis 判定。
     */
    List<Suggestion> selectEvictableByUserId(@Param("userId") Integer userId);

    int insert(Suggestion suggestion);

    /** 全字段更新（管理端编辑） */
    int update(Suggestion suggestion);

    /** 逻辑删除 */
    int softDelete(@Param("id") Long id);

    /** 物理删除（滚动淘汰专用：AI 词轮换出池不进禁词黑名单，允许后续重新生成） */
    int deleteByIds(@Param("ids") List<Long> ids);
}
