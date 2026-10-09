package com.aitdc.controller.rag;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.validation.annotation.Validated;

import com.aitdc.dto.CreateKbRequest;
import com.aitdc.dto.RagChatRequest;
import com.aitdc.dto.UploadTextRequest;
import com.aitdc.model.Kb;
import com.aitdc.rag.RagService;
import com.aitdc.service.permission.CurrentUserService;
import com.aitdc.service.permission.DeptGroupService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import reactor.core.publisher.Flux;

@RestController
@Validated
@RequestMapping("/ai-tdc/rag")
public class RagController {

    private final RagService ragService;
    private final CurrentUserService currentUserService;
    private final DeptGroupService deptGroupService;

    public RagController(RagService ragService, CurrentUserService currentUserService, DeptGroupService deptGroupService) {
        this.ragService = ragService;
        this.currentUserService = currentUserService;
        this.deptGroupService = deptGroupService;
    }

    // ===================== 知识库 =====================

    @GetMapping("/kb/list")
    public Map<String, Object> listKbs() {
        Integer uid = currentUserService.getCurrentUserId();
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("code", 0);
        resp.put("data", ragService.listKbItems(uid));
        // 前端"新建库"按钮显隐依据：企业/部门库创建权由权限码控制,后续指派给角色即生效
        resp.put("can_manage_enterprise", currentUserService.hasPermission(CurrentUserService.KB_ENTERPRISE_PERMISSION));
        resp.put("can_manage_department", currentUserService.hasPermission(CurrentUserService.KB_DEPARTMENT_PERMISSION));
        return resp;
    }

    @PostMapping("/kb/create")
    public Map<String, Object> createKb(@Valid @RequestBody CreateKbRequest req) {
        Integer uid = currentUserService.getCurrentUserId();
        if (uid == null) return err(401, "请先登录");
        String scope = req.scope() == null ? "personal" : req.scope();
        Long deptGroupId = req.deptGroupId();
        // 企业库：需 kb-enterprise 权限码（或 admin），不允许挂部门
        if ("public".equals(scope)) {
            if (!currentUserService.hasPermission(CurrentUserService.KB_ENTERPRISE_PERMISSION)) {
                return err(403, "无权限创建企业知识库");
            }
            deptGroupId = null;
        } else if ("department".equals(scope)) {
            // 部门库：需 kb-department 权限码（或 admin），且必须指定挂载部门节点
            if (!currentUserService.hasPermission(CurrentUserService.KB_DEPARTMENT_PERMISSION)) {
                return err(403, "无权限创建部门知识库");
            }
            if (deptGroupId == null || deptGroupId <= 0) {
                return err(400, "部门知识库必须选择挂载部门");
            }
        } else if ("personal".equals(scope)) {
            // 个人库保持现状：仅本人可见，不涉及部门与权限码
            deptGroupId = null;
        } else {
            return err(400, "非法的可见范围: " + scope);
        }
        Kb kb = ragService.createKb(req.name(), req.description() == null ? "" : req.description(),
            scope, deptGroupId, uid, req.icon() == null ? "📁" : req.icon());
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("code", 0);
        resp.put("message", "创建成功");
        resp.put("data", Map.of("id", kb.getId(), "name", kb.getName()));
        return resp;
    }

    @PostMapping("/kb/{id}/update")
    public Map<String, Object> updateKb(@Positive @PathVariable Long id, @Valid @RequestBody CreateKbRequest req) {
        Integer uid = currentUserService.getCurrentUserId();
        if (uid == null) return err(401, "请先登录");
        boolean ok = ragService.renameKb(id, req.name(), req.description() == null ? "" : req.description(), uid);
        return ok ? okMsg("更新成功") : err(403, "无权限或知识库不存在");
    }

    @DeleteMapping("/kb/{id}")
    public Map<String, Object> deleteKb(@Positive @PathVariable Long id) {
        Integer uid = currentUserService.getCurrentUserId();
        if (uid == null) return err(401, "请先登录");
        boolean ok = ragService.deleteKb(id, uid);
        return ok ? okMsg("删除成功") : err(400, "删除失败(内置知识库不可删除或无权限)");
    }

    @GetMapping("/kb/{id}/docs")
    public Map<String, Object> listDocs(@Positive @PathVariable Long id) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("code", 0);
        resp.put("data", ragService.listKbDocuments(id));
        return resp;
    }

    /**
     * 查看文档全文:按文件名拼接该文件所有分块,返回 JSON(content 字段为全文)
     * 用于前端 Modal 预览
     */
    @GetMapping("/kb/{id}/doc/content")
    public Map<String, Object> docContent(
            @Positive @PathVariable Long id,
            @RequestParam(name = "filename") @NotBlank @Size(max = 255) String filename) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("code", 0);
        resp.put("data", ragService.getDocContent(id, filename));
        return resp;
    }

    /**
     * 下载文档:把分块拼接后的全文以文本附件形式下载。
     * 业务逻辑(取全文/决定 Content-Type/编码文件名)下沉到 RagService.buildDocDownloadResponse。
     */
    @GetMapping("/kb/{id}/doc/download")
    public ResponseEntity<byte[]> downloadDoc(
            @Positive @PathVariable Long id,
            @RequestParam(name = "filename") @NotBlank @Size(max = 255) String filename) {
        return ragService.buildDocDownloadResponse(id, filename);
    }

    /**
     * 删除知识库中指定文件名的所有分块
     */
    @DeleteMapping("/kb/{id}/doc")
    public Map<String, Object> deleteDoc(
            @Positive @PathVariable Long id,
            @RequestParam(name = "filename") @NotBlank @Size(max = 255) String filename) {
        Integer uid = currentUserService.getCurrentUserId();
        if (uid == null) return err(401, "请先登录");
        if (!canManage(id)) return err(403, "无权限管理该知识库");
        int deleted = ragService.deleteDocByFileName(id, filename);
        return deleted > 0 ? okMsg("已删除 " + deleted + " 个分块") : err(404, "文档不存在或已删除");
    }

    @PostMapping("/kb/{id}/upload")
    public Map<String, Object> uploadToKb(
            @Positive @PathVariable Long id,
            @RequestParam(name = "file") @NotNull(message = "file不能为空") MultipartFile file) throws Exception {
        Integer uid = currentUserService.getCurrentUserId();
        if (!canManage(id)) return err(403, "无权限管理该知识库");
        try {
            String msg = ragService.uploadDocumentToKb(id, uid == null ? 0 : uid, file);
            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("code", 0);
            resp.put("message", msg);
            return resp;
        } catch (IllegalArgumentException e) {
            return err(404, e.getMessage());
        }
    }

    /**
     * 部门组织树（前端创建部门库时的 TreeSelect 数据源）
     */
    @GetMapping("/groups")
    public Map<String, Object> listGroups() {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("code", 0);
        resp.put("data", deptGroupService.getGroupTree());
        return resp;
    }

    /**
     * 刷新种子知识库内容：重读包内种子手册重新分块入库（同名文件覆盖旧分块）。
     * 用于"企业知识库/示例知识库内容写错或需更新"的场景，发版后调一次即可。
     */
    @PostMapping("/kb/seed/refresh")
    public Map<String, Object> refreshSeedKbs() {
        Integer uid = currentUserService.getCurrentUserId();
        if (uid == null) return err(401, "请先登录");
        // 刷新种子库等价于管理企业知识库,复用 kb-enterprise 权限码（admin 恒通过）
        if (!currentUserService.hasPermission(CurrentUserService.KB_ENTERPRISE_PERMISSION)) {
            return err(403, "无权限刷新种子知识库");
        }
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("code", 0);
        resp.put("data", ragService.refreshSeedKnowledgeBases());
        return resp;
    }

    /** 当前用户是否可管理该知识库（上传/删除文档前校验） */
    private boolean canManage(Long kbId) {
        Kb kb = ragService.getKb(kbId);
        return kb != null && ragService.canManageKb(kb);
    }

    @GetMapping("/kb/example/preview")
    public Map<String, Object> examplePreview() {
        String content = ragService.loadClasspathText("seed/knowledge-example.md");
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("code", 0);
        resp.put("data", Map.of("content", content == null ? "" : content, "filename", "knowledge-example.md"));
        return resp;
    }

    // ===================== 旧接口(保留) =====================

    @PostMapping("/upload")
    public ResponseEntity<String> upload(
            @RequestParam(name = "file") @NotNull(message = "file不能为空") MultipartFile file) throws Exception {
        return ResponseEntity.ok(ragService.uploadDocument(file));
    }

    @PostMapping("/upload-text")
    public ResponseEntity<String> uploadText(@Valid @RequestBody UploadTextRequest request) {
        return ResponseEntity.ok(ragService.uploadText(request.content(), request.filename()));
    }

    @PostMapping(value = "/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> chat(@Valid @RequestBody RagChatRequest request,
            jakarta.servlet.http.HttpServletResponse servletResponse) {
        // Cache-Control no-transform:禁止中间层(如前端 dev-server gzip 中间件)改写/缓冲响应体
        servletResponse.setHeader(org.springframework.http.HttpHeaders.CACHE_CONTROL,
            "no-cache, no-store, max-age=0, must-revalidate, no-transform");
        // X-Accel-Buffering: no:通知链路上所有 nginx 反代对本响应禁用缓冲,保证 chunk 立即透传
        servletResponse.setHeader("X-Accel-Buffering", "no");
        return ragService.ragChatForUser(request.query(), currentUserService.getCurrentUserId());
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        Integer uid = currentUserService.getCurrentUserId();
        Map<String, Object> s = uid != null ? ragService.getStatusForUser(uid) : ragService.getStatus();
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("code", 0);
        resp.put("data", s);
        return resp;
    }

    @DeleteMapping("/clear")
    public ResponseEntity<String> clear() {
        return ResponseEntity.ok(ragService.clear());
    }

    /**
     * 全量重灌向量：embedding 模型切换后调用，用当前模型对全部知识库分块重建向量。
     * 耗时操作（逐文件分批调用 embedding 接口），切换向量模型后必须执行一次。
     */
    @PostMapping("/reindex")
    public Map<String, Object> reindex() {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("code", 0);
        resp.put("data", ragService.reindexAll());
        return resp;
    }

    // ===================== 响应封装辅助方法 =====================

    private Map<String, Object> err(int code, String msg) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("code", code);
        r.put("message", msg);
        return r;
    }

    private Map<String, Object> okMsg(String msg) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("code", 0);
        r.put("message", msg);
        return r;
    }
}
