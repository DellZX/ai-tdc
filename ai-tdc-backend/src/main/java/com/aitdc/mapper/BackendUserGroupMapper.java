package com.aitdc.mapper;

import java.util.List;

import com.aitdc.config.datasource.TdcDataSource;
import org.apache.ibatis.annotations.Mapper;

import com.aitdc.model.BackendUserGroup;

/**
 * Mapper for backend_user_group table.
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Mapper
@TdcDataSource
public interface BackendUserGroupMapper {

    /**
     * Query user-group links by user id.
     *
     * @param userId user id
     * @return list of user-group links
     */
    List<BackendUserGroup> selectByUserId(Integer userId);
}
