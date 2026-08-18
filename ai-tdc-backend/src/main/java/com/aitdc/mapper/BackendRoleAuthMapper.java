package com.aitdc.mapper;

import java.util.Collection;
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

    /**
     * 批量按 roleId IN 查询 role-auth 链接。
     * 用于一次性收集多个 role 的 authId,避免循环单查 selectByRoleId。
     *
     * @param roleIds role id 集合;为空时返回空列表(避免 SQL IN () 语法错误)
     * @return 命中的 role-auth 链接列表
     */
    List<BackendRoleAuth> selectByRoleIds(Collection<Integer> roleIds);
}
