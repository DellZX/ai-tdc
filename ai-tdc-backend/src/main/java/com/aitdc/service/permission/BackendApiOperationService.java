package com.aitdc.service.permission;

import java.util.Collection;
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

    /**
     * 批量查询多个 API 关联的 api-operation 链接。
     * 内部对空集合兜底返回空列表,避免 SQL IN () 语法错误。
     *
     * @param apiIds API id 集合
     * @return 命中的 api-operation 链接列表;入参为空时返回空列表
     */
    public List<BackendApiOperation> queryByApiIds(Collection<Integer> apiIds) {
        if (apiIds == null || apiIds.isEmpty()) {
            return List.of();
        }
        return backendApiOperationMapper.selectByApiIds(apiIds);
    }
}
