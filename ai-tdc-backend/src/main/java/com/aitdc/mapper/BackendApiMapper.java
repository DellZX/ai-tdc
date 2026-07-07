package com.aitdc.mapper;

import java.util.List;

import com.aitdc.config.datasource.TdcDataSource;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.aitdc.model.BackendApi;

/**
 * Mapper for backend_api table.
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Mapper
@TdcDataSource
public interface BackendApiMapper {

    /**
     * Query all registered APIs.
     *
     * @return list of all backend APIs
     */
    List<BackendApi> selectAll();

    /**
     * Query an API by its URL pattern and HTTP method id.
     *
     * @param pattern request URL pattern
     * @param httpMethodId HTTP method id (see HttpMethod enum)
     * @return matching API, or null
     */
    BackendApi selectByPatternAndHttpMethodId(@Param("pattern") String pattern,
                                              @Param("httpMethodId") Integer httpMethodId);
}
