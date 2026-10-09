package com.aitdc.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;

import com.aitdc.config.datasource.TdcDataSource;
import com.aitdc.model.BackendGroup;

/**
 * Mapper for backend_group table（部门/组树，parent_id 组成层级）。
 *
 * @author ai-tdc
 * @date 2026-10-09
 */
@Mapper
@TdcDataSource
public interface BackendGroupMapper {

    /** 全量部门节点（表数据量小，一次拉全量内存建树/追溯祖先链） */
    List<BackendGroup> selectAll();
}
