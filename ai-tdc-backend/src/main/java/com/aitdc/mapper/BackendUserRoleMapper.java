package com.aitdc.mapper;

import java.util.List;

import com.aitdc.config.datasource.TdcDataSource;
import org.apache.ibatis.annotations.Mapper;

import com.aitdc.model.BackendUserRole;

/**
 * Mapper for backend_user_role table.
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Mapper
@TdcDataSource
public interface BackendUserRoleMapper {

    /**
     * Query user-role links by user id.
     *
     * @param userId user id
     * @return list of user-role links
     */
    List<BackendUserRole> selectByUserId(Integer userId);
}
