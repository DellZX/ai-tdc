package com.aitdc.workspace;

import com.aitdc.model.BackendUser;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/ai-tdc/workspace")
public class WorkspaceController {

    private final WorkspaceService workspaceService;

    public WorkspaceController(WorkspaceService workspaceService) {
        this.workspaceService = workspaceService;
    }

    @PostMapping("/init")
    public Map<String, Object> init() {
        Integer uid = currentUserId();
        if (uid == null) return err(401, "请先登录");
        String schema = workspaceService.initWorkspace(uid);
        return ok(Map.of("schema", schema));
    }

    @GetMapping("/tables")
    public Map<String, Object> listTables() {
        Integer uid = currentUserId();
        if (uid == null) return err(401, "请先登录");
        List<String> tables = workspaceService.listTables(uid);
        return ok(Map.of("tables", tables));
    }

    @PostMapping("/import-tdc")
    public Map<String, Object> importTdc(@RequestBody Map<String, String> req) {
        Integer uid = currentUserId();
        if (uid == null) return err(401, "请先登录");
        try {
            String tdcUrl = req.get("tdcUrl");
            String tableName = req.get("tableName");
            if (tdcUrl == null || tableName == null) {
                return err(400, "参数tdcUrl和tableName不能为空");
            }
            Map<String, Object> result = workspaceService.importTdcData(uid, tdcUrl, tableName);
            return ok(result);
        } catch (IllegalArgumentException e) {
            return err(400, e.getMessage());
        } catch (Exception e) {
            return err(500, "导入失败: " + e.getMessage());
        }
    }

    @PostMapping("/query")
    public Map<String, Object> query(@RequestBody Map<String, String> req) {
        Integer uid = currentUserId();
        if (uid == null) return err(401, "请先登录");
        try {
            String sql = req.get("sql");
            if (sql == null || sql.isBlank()) return err(400, "SQL不能为空");
            Map<String, Object> result = workspaceService.query(uid, sql);
            return ok(result);
        } catch (IllegalArgumentException e) {
            return err(400, e.getMessage());
        } catch (Exception e) {
            return err(500, "查询失败: " + e.getMessage());
        }
    }

    @PostMapping("/ai-query")
    public Map<String, Object> aiQuery(@RequestBody Map<String, String> req) {
        Integer uid = currentUserId();
        if (uid == null) return err(401, "请先登录");
        String question = req.get("question");
        if (question == null || question.isBlank()) return err(400, "问题不能为空");
        Map<String, Object> result = workspaceService.aiQuery(uid, question);
        return ok(result);
    }

    @GetMapping("/schema-info")
    public Map<String, Object> schemaInfo() {
        Integer uid = currentUserId();
        if (uid == null) return err(401, "请先登录");
        String ddl = workspaceService.getSchemaInfoText(uid);
        return ok(Map.of("ddl", ddl));
    }

    @DeleteMapping("/tables/{tableName}")
    public Map<String, Object> deleteTable(@PathVariable String tableName) {
        Integer uid = currentUserId();
        if (uid == null) return err(401, "请先登录");
        try {
            workspaceService.deleteTable(uid, tableName);
            return ok("删除成功");
        } catch (Exception e) {
            return err(500, "删除失败: " + e.getMessage());
        }
    }

    private Integer currentUserId() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) return null;
        Object p = auth.getPrincipal();
        if (p instanceof BackendUser u) return u.getId();
        return null;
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
