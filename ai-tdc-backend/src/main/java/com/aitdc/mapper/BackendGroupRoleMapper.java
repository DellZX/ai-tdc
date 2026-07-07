package com.aitdc.mapper;

import java.util.List;

import com.aitdc.config.datasource.TdcDataSource;
import org.apache.ibatis.annotations.Mapper;

import com.aitdc.model.BackendGroupRole;

/**
 * Mapper for backend_group_role table.
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Mapper
@TdcDataSource
public interface BackendGroupRoleMapper {

    /**
     * Query group-role links by group id.
     *
     * @param groupId group id
     * @return list of group-role links
     */
    List<BackendGroupRole> selectByGroupId(Integer groupId);
}
