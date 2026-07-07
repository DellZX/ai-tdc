package com.aitdc.mapper;

import java.util.List;

import com.aitdc.config.datasource.TdcDataSource;
import org.apache.ibatis.annotations.Mapper;

import com.aitdc.model.BackendOperation;

/**
 * Mapper for backend_operation table.
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Mapper
@TdcDataSource
public interface BackendOperationMapper {

    /**
     * Query an operation by its primary key.
     *
     * @param id operation id
     * @return matching operation, or null
     */
    BackendOperation selectById(Integer id);

    /**
     * Query an operation by its unique name.
     *
     * @param name operation name
     * @return matching operation, or null
     */
    BackendOperation selectByName(String name);

    /**
     * Query child operations by parent id.
     *
     * @param parentId parent operation id
     * @return list of child operations
     */
    List<BackendOperation> selectByParentId(Integer parentId);
}
