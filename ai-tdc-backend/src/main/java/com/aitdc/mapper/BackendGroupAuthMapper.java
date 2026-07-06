package com.aitdc.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;

import com.aitdc.model.BackendGroupAuth;

/**
 * Mapper for backend_group_auth table.
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Mapper
public interface BackendGroupAuthMapper {

    /**
     * Query group-auth links by group id.
     *
     * @param groupId group id
     * @return list of group-auth links
     */
    List<BackendGroupAuth> selectByGroupId(Integer groupId);
}
