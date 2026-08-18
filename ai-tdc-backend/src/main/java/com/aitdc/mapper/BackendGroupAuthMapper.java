package com.aitdc.mapper;

import java.util.Collection;
import java.util.List;

import com.aitdc.config.datasource.TdcDataSource;
import org.apache.ibatis.annotations.Mapper;

import com.aitdc.model.BackendGroupAuth;

/**
 * Mapper for backend_group_auth table.
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Mapper
@TdcDataSource
public interface BackendGroupAuthMapper {

    /**
     * Query group-auth links by group id.
     *
     * @param groupId group id
     * @return list of group-auth links
     */
    List<BackendGroupAuth> selectByGroupId(Integer groupId);

    /**
     * 批量按 groupId IN 查询 group-auth 链接。
     * 用于一次性收集多个 group 的 authId,避免循环单查 selectByGroupId。
     *
     * @param groupIds group id 集合;为空时返回空列表(避免 SQL IN () 语法错误)
     * @return 命中的 group-auth 链接列表
     */
    List<BackendGroupAuth> selectByGroupIds(Collection<Integer> groupIds);
}
