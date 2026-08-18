package com.aitdc.mapper;

import java.util.Collection;
import java.util.List;

import com.aitdc.config.datasource.TdcDataSource;
import org.apache.ibatis.annotations.Mapper;

import com.aitdc.model.BackendApiOperation;

/**
 * Mapper for backend_api_operation table.
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Mapper
@TdcDataSource
public interface BackendApiOperationMapper {

    /**
     * Query API-operation links by API id.
     *
     * @param apiId API id
     * @return list of API-operation links
     */
    List<BackendApiOperation> selectByApiId(Integer apiId);

    /**
     * 批量查询多个 API 关联的 api-operation 链接。
     * 用 IN 列表一次查回多个 apiId 对应的所有行,避免循环单查。
     *
     * @param apiIds API id 集合;为空时返回空列表(避免 SQL IN () 语法错误)
     * @return 所有命中 apiId 的 api-operation 链接列表
     */
    List<BackendApiOperation> selectByApiIds(Collection<Integer> apiIds);
}
