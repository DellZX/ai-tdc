package com.aitdc.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;

import com.aitdc.model.BackendUserAuth;

/**
 * Mapper for backend_user_auth table.
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Mapper
public interface BackendUserAuthMapper {

    /**
     * Query user-auth links by user id.
     *
     * @param userId user id
     * @return list of user-auth links
     */
    List<BackendUserAuth> selectByUserId(Integer userId);
}
