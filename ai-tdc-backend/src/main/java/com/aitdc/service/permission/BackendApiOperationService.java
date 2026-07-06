package com.aitdc.service.permission;

import java.util.List;

import org.springframework.stereotype.Service;

import com.aitdc.mapper.BackendApiOperationMapper;
import com.aitdc.model.BackendApiOperation;

/**
 * Service for querying API-operation links.
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Service
public class BackendApiOperationService {

    private final BackendApiOperationMapper backendApiOperationMapper;

    public BackendApiOperationService(BackendApiOperationMapper backendApiOperationMapper) {
        this.backendApiOperationMapper = backendApiOperationMapper;
    }

    /**
     * Query API-operation links by API id.
     *
     * @param apiId API id
     * @return list of API-operation links
     */
    public List<BackendApiOperation> queryByApiId(Integer apiId) {
        return backendApiOperationMapper.selectByApiId(apiId);
    }
}
