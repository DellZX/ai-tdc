package com.aitdc.controller.workspace;

import com.aitdc.dto.AiQueryRequest;
import com.aitdc.dto.ImportTdcRequest;
import com.aitdc.dto.QueryRequest;
import com.aitdc.dto.TableCreateRequest;
import com.aitdc.service.permission.CurrentUserService;
import com.aitdc.service.workspace.WorkspaceService;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@Validated
@RequestMapping("/ai-tdc/workspace")
public class WorkspaceController {

    private final WorkspaceService workspaceService;
    private final CurrentUserService currentUserService;

    public WorkspaceController(WorkspaceService workspaceService, CurrentUserService currentUserService) {
        this.workspaceService = workspaceService;
        this.currentUserService = currentUserService;
    }

    @PostMapping("/init")
    public Map<String, Object> init() {
        Integer uid = currentUserService.getCurrentUserId();
        if (uid == null) return err(401, "请先登录");
        String schema = workspaceService.initWorkspace(uid);
        return ok(Map.of("schema", schema));
    }

    @GetMapping("/tables")
    public Map<String, Object> listTables() {
        Integer uid = currentUserService.getCurrentUserId();
        if (uid == null) return err(401, "请先登录");
        List<String> tables = workspaceService.listTables(uid);
        return ok(Map.of("tables", tables));
    }

    @PostMapping("/import-tdc")
    public Map<String, Object> importTdc(@Valid @RequestBody ImportTdcRequest request) {
        Integer uid = currentUserService.getCurrentUserId();
        if (uid == null) return err(401, "请先登录");
        try {
            Map<String, Object> result = workspaceService.importTdcData(uid, request.tdcUrl(), request.tableName());
            return ok(result);
        } catch (IllegalArgumentException e) {
            return err(400, e.getMessage());
        } catch (Exception e) {
            return err(500, "导入失败: " + e.getMessage());
        }
    }

    @PostMapping("/query")
    public Map<String, Object> query(@Valid @RequestBody QueryRequest request) {
        Integer uid = currentUserService.getCurrentUserId();
        if (uid == null) return err(401, "请先登录");
        try {
            Map<String, Object> result = workspaceService.query(uid, request.sql());
            return ok(result);
        } catch (IllegalArgumentException e) {
            return err(400, e.getMessage());
        } catch (Exception e) {
            return err(500, "查询失败: " + e.getMessage());
        }
    }

    @PostMapping("/ai-query")
    public Map<String, Object> aiQuery(@Valid @RequestBody AiQueryRequest request) {
        Integer uid = currentUserService.getCurrentUserId();
        if (uid == null) return err(401, "请先登录");
        Map<String, Object> result = workspaceService.aiQuery(uid, request.question());
        return ok(result);
    }

    @GetMapping("/schema-info")
    public Map<String, Object> schemaInfo() {
        Integer uid = currentUserService.getCurrentUserId();
        if (uid == null) return err(401, "请先登录");
        String ddl = workspaceService.getSchemaInfoText(uid);
        return ok(Map.of("ddl", ddl));
    }

    @PostMapping("/tables")
    public Map<String, Object> createTable(@Valid @RequestBody TableCreateRequest request) {
        Integer uid = currentUserService.getCurrentUserId();
        if (uid == null) return err(401, "请先登录");
        try {
            workspaceService.createTable(uid, request);
            return ok("建表成功");
        } catch (IllegalArgumentException e) {
            return err(400, e.getMessage());
        } catch (Exception e) {
            return err(500, "建表失败: " + e.getMessage());
        }
    }

    @DeleteMapping("/tables/{tableName}")
    public Map<String, Object> deleteTable(
            @PathVariable
            @Size(max = 100, message = "tableName长度不能超过100")
            @Pattern(regexp = "^[a-zA-Z][a-zA-Z0-9_]*$", message = "tableName只支持字母、数字和下划线，且必须以字母开头")
            String tableName) {
        Integer uid = currentUserService.getCurrentUserId();
        if (uid == null) return err(401, "请先登录");
        try {
            workspaceService.deleteTable(uid, tableName);
            return ok("删除成功");
        } catch (Exception e) {
            return err(500, "删除失败: " + e.getMessage());
        }
    }

    private Map<String, Object> err(int code, String msg) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("code", code);
        r.put("message", msg);
        return r;
    }

    private Map<String, Object> ok(Object data) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("code", 0);
        r.put("message", "success");
        r.put("data", data);
        return r;
    }
}
