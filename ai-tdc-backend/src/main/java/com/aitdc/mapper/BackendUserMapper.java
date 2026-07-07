package com.aitdc.mapper;

import com.aitdc.config.datasource.TdcDataSource;
import org.apache.ibatis.annotations.Mapper;

import com.aitdc.model.BackendUser;

/**
 * Mapper for backend_user table.
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Mapper
@TdcDataSource
public interface BackendUserMapper {

    /**
     * Query a user by its primary key.
     *
     * @param id user id
     * @return matching user, or null
     */
    BackendUser selectById(Integer id);

    /**
     * Query a user by username (email).
     *
     * @param username username / email
     * @return matching user, or null
     */
    BackendUser selectByUsername(String username);
}
