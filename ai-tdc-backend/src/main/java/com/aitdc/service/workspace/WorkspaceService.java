package com.aitdc.service.workspace;

import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.aitdc.dto.TableCreateRequest;

@Service
public class WorkspaceService {

    private final WorkspaceSchemaService workspaceSchemaService;
    private final WorkspaceImportService workspaceImportService;
    private final WorkspaceQueryService workspaceQueryService;

    public WorkspaceService(WorkspaceSchemaService workspaceSchemaService,
                            WorkspaceImportService workspaceImportService,
                            WorkspaceQueryService workspaceQueryService) {
        this.workspaceSchemaService = workspaceSchemaService;
        this.workspaceImportService = workspaceImportService;
        this.workspaceQueryService = workspaceQueryService;
    }

    public String initWorkspace(Integer userId) {
        return workspaceSchemaService.initWorkspace(userId);
    }

    public List<String> listTables(Integer userId) {
        return workspaceSchemaService.listTables(userId);
    }

    public Map<String, Object> importTdcData(Integer userId, String tdcUrl, String tableName) throws Exception {
        return workspaceImportService.importTdcData(userId, tdcUrl, tableName);
    }

    public Map<String, Object> query(Integer userId, String sql) {
        return workspaceQueryService.query(userId, sql);
    }

    public Map<String, Object> aiQuery(Integer userId, String question) {
        return workspaceQueryService.aiQuery(userId, question);
    }

    public String getSchemaInfoText(Integer userId) {
        return workspaceSchemaService.getSchemaInfoText(userId);
    }

    public void createTable(Integer userId, TableCreateRequest request) {
        workspaceSchemaService.createTable(userId, request);
    }

    public void deleteTable(Integer userId, String tableName) {
        workspaceSchemaService.deleteTable(userId, tableName);
    }
}
