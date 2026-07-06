package com.aitdc.service.permission;

import java.util.List;

import org.springframework.stereotype.Service;

import com.aitdc.mapper.BackendApiMapper;
import com.aitdc.model.BackendApi;

/**
 * Service for querying registered backend APIs.
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Service
public class BackendApiService {

    private final BackendApiMapper backendApiMapper;

    public BackendApiService(BackendApiMapper backendApiMapper) {
        this.backendApiMapper = backendApiMapper;
    }

    /**
     * Query all registered APIs.
     *
     * @return list of all backend APIs
     */
    public List<BackendApi> queryAll() {
        return backendApiMapper.selectAll();
    }

    /**
     * Query an API by its URL pattern and HTTP method id.
     *
     * @param pattern request URL pattern
     * @param httpMethodId HTTP method id (see HttpMethod enum)
     * @return matching API, or null
     */
    public BackendApi queryByPatternAndHttpMethod(String pattern, Integer httpMethodId) {
        return backendApiMapper.selectByPatternAndHttpMethodId(pattern, httpMethodId);
    }
}
