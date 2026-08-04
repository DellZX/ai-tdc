package com.aitdc.controller.skill;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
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
import com.aitdc.model.Skill;
import com.aitdc.model.SkillFile;
import com.aitdc.service.SkillPackageService;
import com.aitdc.service.SkillService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/ai-tdc/skills")
public class SkillController {

    private final SkillService skillService;
    private final SkillPackageService skillPackageService;
    private final ObjectMapper objectMapper;

    public SkillController(SkillService skillService, SkillPackageService skillPackageService) {
        this.skillService = skillService;
        this.skillPackageService = skillPackageService;
        this.objectMapper = new ObjectMapper();
    }

    @GetMapping
    public Map<String, Object> list() {
        List<Skill> skills = skillService.listPublicSkills();
        List<Map<String, Object>> data = skills.stream()
            .map(this::toDto)
            .toList();
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 0);
        response.put("data", data);
        return response;
    }

    @GetMapping("/search")
    public Map<String, Object> search(@RequestParam(required = false) String keyword) {
        List<Skill> skills = skillService.searchPublic(keyword);
        List<Map<String, Object>> data = skills.stream()
            .map(this::toDto)
            .toList();
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 0);
        response.put("data", data);
        return response;
    }

    @GetMapping("/leaderboard")
    public Map<String, Object> leaderboard() {
        List<Map<String, Object>> data = skillService.getLeaderboard();
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 0);
        response.put("data", data);
        return response;
    }

    @GetMapping("/{id}")
    public Map<String, Object> detail(@PathVariable Long id) {
        Skill skill = skillService.getSkillById(id);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 0);
        response.put("data", skill != null ? toDto(skill) : null);
        return response;
    }

    @PostMapping("/{id}/install")
    public Map<String, Object> install(@PathVariable Long id) {
        Integer userId = currentUserId();
        if (userId == null) {
            return error(401, "请先登录");
        }
        boolean installed = skillService.installSkill(id, userId);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 0);
        response.put("message", installed ? "安装成功" : "已安装过");
        return response;
    }

    @PostMapping("/{id}/uninstall")
    public Map<String, Object> uninstall(@PathVariable Long id) {
        Integer userId = currentUserId();
        if (userId == null) {
            return error(401, "请先登录");
        }
        boolean uninstalled = skillService.uninstallSkill(id, userId);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 0);
        response.put("message", uninstalled ? "卸载成功" : "未安装该技能");
        return response;
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable Long id) {
        Integer userId = currentUserId();
        if (userId == null) {
            return error(401, "请先登录");
        }
        boolean deleted = skillService.deleteSkill(id, userId);
        Map<String, Object> response = new LinkedHashMap<>();
        if (deleted) {
            response.put("code", 0);
            response.put("message", "删除成功");
        } else {
            response.put("code", 403);
            response.put("message", "无权删除该技能");
        }
        return response;
    }

    @PostMapping
    public Map<String, Object> create(@RequestBody SkillDTO dto) {
        Integer userId = currentUserId();
        if (userId == null) {
            return error(401, "请先登录");
        }
        String author = currentUsername(userId);
        if (skillService.findByNameAndOwner(dto.getName(), userId) != null) {
            return error(400, "已存在同名技能");
        }
        Skill skill = new Skill();
        skill.setName(dto.getName());
        skill.setDescription(dto.getDescription());
        skill.setAuthor(author);
        skill.setTags(dto.getTags());
        skill.setSystemPrompt(dto.getSystemPrompt());
        skill.setOverview(dto.getOverview());
        skill.setContent(dto.getContent());
        skill.setExample(dto.getExample());
        skill.setOwnerId(userId);
        if (dto.getCatalog() != null) {
            skill.setCatalog(dto.getCatalog());
        }
        Skill created = skillService.createSkill(skill);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 0);
        response.put("message", "创建成功");
        response.put("data", toDto(created));
        return response;
    }

    @GetMapping("/installed")
    public Map<String, Object> installed() {
        Integer userId = currentUserId();
        if (userId == null) {
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("code", 0);
            response.put("data", List.of());
            return response;
        }
        List<Skill> skills = skillService.listInstalledSkills(userId);
        List<Map<String, Object>> data = skills.stream()
            .map(this::toDto)
            .toList();
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 0);
        response.put("data", data);
        return response;
    }

    /**
     * 压缩包上传: 接收 .zip 文件,解压解析后入库。
     * <p>要求 ZIP 根目录下含 SKILL.md(全大写),frontmatter 含 name/description 等字段。</p>
     *
     * @param file ZIP 压缩包
     * @return 创建后的 Skill 元信息
     */
    @PostMapping("/upload-by-package")
    public Map<String, Object> uploadByPackage(@RequestParam("file") MultipartFile file) {
        Integer userId = currentUserId();
        if (userId == null) {
            return error(401, "请先登录");
        }
        String ownerName = currentUsername(userId);
        try {
            Skill skill = skillPackageService.processUpload(file, userId, ownerName);
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("code", 0);
            response.put("message", "上传成功");
            response.put("data", toDto(skill));
            return response;
        } catch (IllegalArgumentException e) {
            return error(400, e.getMessage());
        } catch (IOException e) {
            return error(500, "解压失败: " + e.getMessage());
        } catch (Exception e) {
            return error(500, "上传失败: " + e.getMessage());
        }
    }

    /**
     * 预解析: 上传 ZIP 后仅解析元信息不入库,供前端预览确认。
     */
    @PostMapping("/parse-package")
    public Map<String, Object> parsePackage(@RequestParam("file") MultipartFile file) {
        try {
            Skill skill = skillPackageService.parseSkillPackage(file);
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("code", 0);
            response.put("data", toDto(skill));
            return response;
        } catch (IllegalArgumentException e) {
            return error(400, e.getMessage());
        } catch (IOException e) {
            return error(500, "解析失败: " + e.getMessage());
        }
    }

    /**
     * 查询 Skill 的文件列表(不含二进制内容)。
     */
    @GetMapping("/{id}/files")
    public Map<String, Object> files(@PathVariable Long id) {
        List<SkillFile> files = skillPackageService.listFiles(id);
        List<Map<String, Object>> data = files.stream()
            .map(this::toFileDto)
            .toList();
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 0);
        response.put("data", data);
        return response;
    }

    /**
     * 下载 Skill 压缩包: 把已存储的文件重新打包为 ZIP 返回。
     */
    @GetMapping("/{id}/download")
    public ResponseEntity<ByteArrayResource> download(@PathVariable Long id) {
        Skill skill = skillService.getSkillById(id);
        if (skill == null) {
            return ResponseEntity.notFound().build();
        }
        List<SkillFile> files = skillPackageService.listFilesWithContent(id);
        if (files.isEmpty()) {
            return ResponseEntity.notFound().build();
        }

        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            try (ZipOutputStream zos = new ZipOutputStream(baos)) {
                for (SkillFile sf : files) {
                    ZipEntry entry = new ZipEntry(sf.getRelativePath());
                    zos.putNextEntry(entry);
                    if (sf.getContent() != null) {
                        zos.write(sf.getContent());
                    }
                    zos.closeEntry();
                }
            }
            byte[] zipBytes = baos.toByteArray();
            String fileName = skill.getName() + "-v" + (skill.getVersion() != null ? skill.getVersion() : "1.0.0") + ".zip";
            String contentDisposition = "attachment; filename=\"" + fileName + "\"; filename*=UTF-8''"
                + java.net.URLEncoder.encode(fileName, java.nio.charset.StandardCharsets.UTF_8);

            return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition)
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .contentLength(zipBytes.length)
                .body(new ByteArrayResource(zipBytes));
        } catch (IOException e) {
            return ResponseEntity.internalServerError().build();
        }
    }

    private Map<String, Object> error(int code, String message) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("code", code);
        resp.put("message", message);
        return resp;
    }

    private Integer currentUserId() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            return null;
        }
        Object principal = auth.getPrincipal();
        if (principal instanceof BackendUser user) {
            return user.getId();
        }
        return null;
    }

    private String currentUsername(Integer userId) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated()) {
            Object principal = auth.getPrincipal();
            if (principal instanceof BackendUser user) {
                String name = user.getUsername();
                if (name != null && !name.isBlank()) {
                    return name;
                }
            }
        }
        return "员工" + userId;
    }

    private Map<String, Object> toDto(Skill skill) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", skill.getId());
        dto.put("name", skill.getName());
        dto.put("description", skill.getDescription());
        dto.put("author", skill.getAuthor());
        dto.put("downloads", skill.getDownloads());
        dto.put("tags", parseTags(skill.getTags()));
        dto.put("is_public", Integer.valueOf(1).equals(skill.getIsPublic()));
        dto.put("feishu_enabled", Integer.valueOf(1).equals(skill.getFeishuEnabled()));
        dto.put("system_prompt", skill.getSystemPrompt());
        dto.put("overview", skill.getOverview());
        dto.put("catalog", parseCatalog(skill.getCatalog()));
        dto.put("content", skill.getContent());
        dto.put("example", skill.getExample());
        dto.put("owner_id", skill.getOwnerId());
        dto.put("version", skill.getVersion());
        dto.put("size_bytes", skill.getSizeBytes());
        dto.put("file_count", skill.getFileCount());
        dto.put("skill_type", skill.getSkillType());
        return dto;
    }

    /** 文件列表 DTO(不含 BLOB content,只返回元信息)。 */
    private Map<String, Object> toFileDto(SkillFile sf) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", sf.getId());
        dto.put("skill_id", sf.getSkillId());
        dto.put("relative_path", sf.getRelativePath());
        dto.put("file_name", sf.getFileName());
        dto.put("file_ext", sf.getFileExt());
        dto.put("file_size", sf.getFileSize());
        dto.put("is_entry", Integer.valueOf(1).equals(sf.getIsEntry()));
        return dto;
    }

    private List<String> parseTags(String tags) {
        if (tags == null || tags.isBlank()) {
            return List.of();
        }
        return Arrays.stream(tags.split(","))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .toList();
    }

    private List<Map<String, String>> parseCatalog(String catalog) {
        if (catalog == null || catalog.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(catalog, new TypeReference<List<Map<String, String>>>() {});
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }

    public static class SkillDTO {
        private String name;
        private String description;
        private String tags;
        private String systemPrompt;
        private String overview;
        private String catalog;
        private String content;
        private String example;

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }
        public String getTags() { return tags; }
        public void setTags(String tags) { this.tags = tags; }
        public String getSystemPrompt() { return systemPrompt; }
        public void setSystemPrompt(String systemPrompt) { this.systemPrompt = systemPrompt; }
        public String getOverview() { return overview; }
        public void setOverview(String overview) { this.overview = overview; }
        public String getCatalog() { return catalog; }
        public void setCatalog(String catalog) { this.catalog = catalog; }
        public String getContent() { return content; }
        public void setContent(String content) { this.content = content; }
        public String getExample() { return example; }
        public void setExample(String example) { this.example = example; }
    }
}
