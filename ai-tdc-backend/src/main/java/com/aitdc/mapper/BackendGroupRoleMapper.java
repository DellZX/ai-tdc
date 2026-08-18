package com.aitdc.mapper;

import java.util.Collection;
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

    /**
     * 批量按 groupId IN 查询 group-role 链接。
     * 用于一次性收集多个 group 的 roleId,避免循环单查 selectByGroupId。
     *
     * @param groupIds group id 集合;为空时返回空列表(避免 SQL IN () 语法错误)
     * @return 命中的 group-role 链接列表
     */
    List<BackendGroupRole> selectByGroupIds(Collection<Integer> groupIds);
}
