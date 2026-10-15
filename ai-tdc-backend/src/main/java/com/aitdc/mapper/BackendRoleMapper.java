package com.aitdc.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;

import com.aitdc.config.datasource.TdcDataSource;
import com.aitdc.model.BackendRole;

/**
 * Mapper for backend_role table.
 *
 * @author ai-tdc
 * @date 2026-10-15
 */
@Mapper
@TdcDataSource
public interface BackendRoleMapper {

    /**
     * Query all roles ordered by id (role dropdown data source for table grant management).
     *
     * @return list of roles
     */
    List<BackendRole> selectAll();
}
