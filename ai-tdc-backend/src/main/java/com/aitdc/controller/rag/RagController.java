package com.aitdc.controller.rag;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.core.io.ClassPathResource;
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

import com.aitdc.model.Kb;
import com.aitdc.rag.RagService;
import com.aitdc.service.permission.CurrentUserService;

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

    public RagController(RagService ragService, CurrentUserService currentUserService) {
        this.ragService = ragService;
        this.currentUserService = currentUserService;
    }

    // ===================== 知识库 =====================

    @GetMapping("/kb/list")
    public Map<String, Object> listKbs() {
        Integer uid = currentUserService.getCurrentUserId();
        List<Kb> kbs = ragService.listAvailableKbs(uid);
        List<Map<String, Object>> data = new ArrayList<>();
        for (Kb k : kbs) {
            Map<String, Object> dto = new LinkedHashMap<>();
            dto.put("id", k.getId());
            dto.put("name", k.getName());
            dto.put("description", k.getDescription());
            dto.put("scope", k.getScope());
            dto.put("owner_id", k.getOwnerId());
            dto.put("icon", k.getIcon());
            dto.put("is_seed", k.getIsSeed());
            dto.put("doc_count", ragService.countKbDocuments(k.getId()));
            dto.put("created_at", k.getCreatedAt());
            data.add(dto);
        }
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("code", 0);
        resp.put("data", data);
        return resp;
    }

    @PostMapping("/kb/create")
    public Map<String, Object> createKb(@Valid @RequestBody CreateKbRequest req) {
        Integer uid = currentUserService.getCurrentUserId();
        if (uid == null) return err(401, "请先登录");
        Kb kb = ragService.createKb(req.name(), req.description() == null ? "" : req.description(),
            req.scope() == null ? "personal" : req.scope(), uid, req.icon() == null ? "📁" : req.icon());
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
        Map<String, Object> data = ragService.getDocContent(id, filename);
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("code", 0);
        resp.put("data", data);
        return resp;
    }

    /**
     * 下载文档:把分块拼接后的全文以文本附件形式下载
     * - PDF/Word 等原始二进制文件未存储,这里下载的是提取后的纯文本
     * - 根据原文件扩展名决定 Content-Type(.md 用 markdown,其他用 text/plain)
     */
    @GetMapping("/kb/{id}/doc/download")
    public ResponseEntity<byte[]> downloadDoc(
            @Positive @PathVariable Long id,
            @RequestParam(name = "filename") @NotBlank @Size(max = 255) String filename) {
        Map<String, Object> data = ragService.getDocContent(id, filename);
        String content = String.valueOf(data.getOrDefault("content", ""));
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);

        // 根据扩展名决定 Content-Type
        String contentType = "text/plain; charset=UTF-8";
        String lower = filename == null ? "" : filename.toLowerCase();
        if (lower.endsWith(".md")) {
            contentType = "text/markdown; charset=UTF-8";
        } else if (lower.endsWith(".html") || lower.endsWith(".htm")) {
            contentType = "text/html; charset=UTF-8";
        }

        // RFC 5987: 文件名含非 ASCII 字符时用 filename* 编码
        String encodedName = java.net.URLEncoder.encode(filename, StandardCharsets.UTF_8).replace("+", "%20");
        String disposition = String.format("attachment; filename=\"%s\"; filename*=UTF-8''%s",
            encodedName, encodedName);

        return ResponseEntity.ok()
            .header("Content-Type", contentType)
            .header("Content-Disposition", disposition)
            .body(bytes);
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
        int deleted = ragService.deleteDocByFileName(id, filename);
        return deleted > 0 ? okMsg("已删除 " + deleted + " 个分块") : err(404, "文档不存在或已删除");
    }

    @PostMapping("/kb/{id}/upload")
    public Map<String, Object> uploadToKb(
            @Positive @PathVariable Long id,
            @RequestParam(name = "file") @NotNull(message = "file不能为空") MultipartFile file) throws Exception {
        Integer uid = currentUserService.getCurrentUserId();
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

    @GetMapping("/kb/example/preview")
    public Map<String, Object> examplePreview() {
        String content = loadClasspathText("seed/knowledge-example.md");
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
    public Flux<String> chat(@Valid @RequestBody RagChatRequest request) {
        return ragService.ragChat(request.query());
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

    // ===================== helpers =====================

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

    private String loadClasspathText(String path) {
        try {
            ClassPathResource res = new ClassPathResource(path);
            if (!res.exists()) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(res.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) sb.append(line).append("\n");
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    public record CreateKbRequest(
            @NotBlank(message = "name不能为空")
            @Size(max = 100, message = "name长度不能超过100")
            String name,
            @Size(max = 500, message = "description长度不能超过500")
            String description,
            @Size(max = 20, message = "scope长度不能超过20")
            String scope,
            @Size(max = 20, message = "icon长度不能超过20")
            String icon) {
    }

    public record UploadTextRequest(
            @NotBlank(message = "content不能为空")
            @Size(max = 20000, message = "content长度不能超过20000")
            String content,
            @NotBlank(message = "filename不能为空")
            @Size(max = 255, message = "filename长度不能超过255")
            String filename) {
    }

    public record RagChatRequest(
            @NotBlank(message = "query不能为空")
            @Size(max = 500, message = "query长度不能超过500")
            String query) {
    }
}
