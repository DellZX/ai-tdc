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

    /**
     * 查询全部 operation 记录,用于在内存中构建父子树完成递归遍历,
     * 避免 {@code collectLeafOperations} 递归每层都查 Mapper 形成 N+1。
     *
     * @return 全部 operation 列表
     */
    List<BackendOperation> selectAll();
}
