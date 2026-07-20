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
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.aitdc.model.BackendUser;
import com.aitdc.model.Kb;
import com.aitdc.rag.RagService;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import reactor.core.publisher.Flux;

@RestController
@RequestMapping("/ai-tdc/rag")
public class RagController {

    private final RagService ragService;

    public RagController(RagService ragService) {
        this.ragService = ragService;
    }

    // ===================== 知识库 =====================

    @GetMapping("/kb/list")
    public Map<String, Object> listKbs() {
        Integer uid = currentUserId();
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
    public Map<String, Object> createKb(@RequestBody CreateKbRequest req) {
        Integer uid = currentUserId();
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
    public Map<String, Object> updateKb(@PathVariable Long id, @RequestBody CreateKbRequest req) {
        Integer uid = currentUserId();
        if (uid == null) return err(401, "请先登录");
        boolean ok = ragService.renameKb(id, req.name(), req.description() == null ? "" : req.description(), uid);
        return ok ? okMsg("更新成功") : err(403, "无权限或知识库不存在");
    }

    @DeleteMapping("/kb/{id}")
    public Map<String, Object> deleteKb(@PathVariable Long id) {
        Integer uid = currentUserId();
        if (uid == null) return err(401, "请先登录");
        boolean ok = ragService.deleteKb(id, uid);
        return ok ? okMsg("删除成功") : err(400, "删除失败(内置知识库不可删除或无权限)");
    }

    @GetMapping("/kb/{id}/docs")
    public Map<String, Object> listDocs(@PathVariable Long id) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("code", 0);
        resp.put("data", ragService.listKbDocuments(id));
        return resp;
    }

    @PostMapping("/kb/{id}/upload")
    public Map<String, Object> uploadToKb(@PathVariable Long id, @RequestParam("file") MultipartFile file) throws Exception {
        Integer uid = currentUserId();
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
    public ResponseEntity<String> upload(@RequestParam("file") MultipartFile file) throws Exception {
        return ResponseEntity.ok(ragService.uploadDocument(file));
    }

    @PostMapping("/upload-text")
    public ResponseEntity<String> uploadText(@RequestBody UploadTextRequest request) {
        return ResponseEntity.ok(ragService.uploadText(request.content(), request.filename()));
    }

    @PostMapping(value = "/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> chat(@RequestBody RagChatRequest request) {
        return ragService.ragChat(request.query());
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        Integer uid = currentUserId();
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

    public record CreateKbRequest(String name, String description, String scope, String icon) {}
    public record UploadTextRequest(String content, String filename) {}
    public record RagChatRequest(String query) {}
}
