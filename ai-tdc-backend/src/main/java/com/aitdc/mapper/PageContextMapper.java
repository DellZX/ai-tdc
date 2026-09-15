package com.aitdc.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.aitdc.config.datasource.AiTdcDataSource;
import com.aitdc.model.PageContext;

/**
 * 页面上下文字典 Mapper。
 *
 * @author ai-tdc
 * @date 2026-09-15
 */
@Mapper
@AiTdcDataSource
public interface PageContextMapper {

    /** 按路由精确查询（未删除） */
    PageContext selectByRoute(@Param("pageRoute") String pageRoute);

    /** 按 id 查询 */
    PageContext selectById(@Param("id") Long id);

    /** 查询全部未删除页面（按路由排序，管理页与前缀匹配用） */
    List<PageContext> selectAll();

    /** 新增页面上下文 */
    int insert(PageContext record);

    /** 更新页面上下文（按 id） */
    int update(PageContext record);

    /** 逻辑删除 */
    int deleteById(@Param("id") Long id);
}
