package com.aitdc.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.aitdc.config.datasource.AiTdcDataSource;
import com.aitdc.model.PageApiRel;

/**
 * 页面关联接口映射 Mapper。
 *
 * @author ai-tdc
 * @date 2026-10-22
 */
@Mapper
@AiTdcDataSource
public interface PageApiRelMapper {

    /** 按路由查询全部活跃映射（会话解析与管理页共用） */
    List<PageApiRel> selectByRoute(@Param("pageRoute") String pageRoute);

    /** 查询全部活跃映射（按路由+路径排序，管理页分组展示） */
    List<PageApiRel> selectAll();

    /** 逻辑删除某路由的全部活跃映射（全量覆盖保存的第一步） */
    int softDeleteByRoute(@Param("pageRoute") String pageRoute);

    /** 逐条插入映射（ON CONFLICT 幂等：与部分唯一索引谓词一致） */
    int insert(PageApiRel record);

    /** 按路由统计活跃映射数（覆盖保存第二步判空用） */
    int countByRoute(@Param("pageRoute") String pageRoute);
}
