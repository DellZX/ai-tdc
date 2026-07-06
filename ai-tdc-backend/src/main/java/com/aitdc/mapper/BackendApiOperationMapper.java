package com.aitdc.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;

import com.aitdc.model.BackendApiOperation;

/**
 * Mapper for backend_api_operation table.
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Mapper
public interface BackendApiOperationMapper {

    /**
     * Query API-operation links by API id.
     *
     * @param apiId API id
     * @return list of API-operation links
     */
    List<BackendApiOperation> selectByApiId(Integer apiId);
}
