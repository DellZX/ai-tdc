package com.aitdc.mapper;

import java.util.List;

import com.aitdc.config.datasource.TdcDataSource;
import org.apache.ibatis.annotations.Mapper;

import com.aitdc.model.BackendUserAuth;

/**
 * Mapper for backend_user_auth table.
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Mapper
@TdcDataSource
public interface BackendUserAuthMapper {

    /**
     * Query user-auth links by user id.
     *
     * @param userId user id
     * @return list of user-auth links
     */
    List<BackendUserAuth> selectByUserId(Integer userId);
}
