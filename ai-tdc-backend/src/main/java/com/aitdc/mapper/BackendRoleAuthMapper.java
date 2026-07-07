package com.aitdc.mapper;

import java.util.List;

import com.aitdc.config.datasource.TdcDataSource;
import org.apache.ibatis.annotations.Mapper;

import com.aitdc.model.BackendRoleAuth;

/**
 * Mapper for backend_role_auth table.
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Mapper
@TdcDataSource
public interface BackendRoleAuthMapper {

    /**
     * Query role-auth links by role id.
     *
     * @param roleId role id
     * @return list of role-auth links
     */
    List<BackendRoleAuth> selectByRoleId(Integer roleId);
}
