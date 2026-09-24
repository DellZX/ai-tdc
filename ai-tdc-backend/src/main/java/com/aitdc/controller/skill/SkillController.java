package com.aitdc.controller.skill;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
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

import com.aitdc.dto.SkillDTO;
import com.aitdc.dto.SkillPackageDownload;
import com.aitdc.model.Skill;
import com.aitdc.model.SkillFile;
import com.aitdc.service.SkillPackageService;
import com.aitdc.service.SkillService;
import com.aitdc.service.permission.CurrentUserService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

@RestController
@Validated
@RequestMapping("/ai-tdc/skills")
public class SkillController {

    private final SkillService skillService;
    private final SkillPackageService skillPackageService;
    private final CurrentUserService currentUserService;

    public SkillController(SkillService skillService,
                           SkillPackageService skillPackageService,
                           CurrentUserService currentUserService) {
        this.skillService = skillService;
        this.skillPackageService = skillPackageService;
        this.currentUserService = currentUserService;
    }

    /**
     * 技能广场列表：source 可选筛选来源（self=内部生成 / market=市场同步，不传=全部）。
     */
    @GetMapping
    public Map<String, Object> list(
            @RequestParam(name = "source", required = false) @Size(max = 20) String source) {
        List<Skill> skills = skillService.listPublicSkills(source);
        List<Map<String, Object>> data = skills.stream()
            .map(skillService::toSkillDto)
            .toList();
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 0);
        response.put("data", data);
        return response;
    }

    @GetMapping("/search")
    public Map<String, Object> search(
            @RequestParam(name = "keyword", required = false) @Size(max = 100) String keyword) {
        List<Skill> skills = skillService.searchPublic(keyword);
        List<Map<String, Object>> data = skills.stream()
            .map(skillService::toSkillDto)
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
    public Map<String, Object> detail(@Positive @PathVariable Long id) {
        Skill skill = skillService.getSkillById(id);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 0);
        response.put("data", skill != null ? skillService.toSkillDto(skill) : null);
        return response;
    }

    @PostMapping("/{id}/install")
    public Map<String, Object> install(@Positive @PathVariable Long id) {
        Integer userId = currentUserService.getCurrentUserId();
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
    public Map<String, Object> uninstall(@Positive @PathVariable Long id) {
        Integer userId = currentUserService.getCurrentUserId();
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
    public Map<String, Object> delete(@Positive @PathVariable Long id) {
        Integer userId = currentUserService.getCurrentUserId();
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

    /**
     * 创建技能。字段组装逻辑下沉到 SkillService.createSkillFromDto,
     * Controller 仅负责取 userId/author 与同名校验。
     */
    @PostMapping
    public Map<String, Object> create(@Valid @RequestBody SkillDTO dto) {
        Integer userId = currentUserService.getCurrentUserId();
        if (userId == null) {
            return error(401, "请先登录");
        }
        String author = currentUserService.getCurrentUsernameOrDefault(userId);
        if (skillService.findByNameAndOwner(dto.getName(), userId) != null) {
            return error(400, "已存在同名技能");
        }
        Skill created = skillService.createSkillFromDto(dto, userId, author);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 0);
        response.put("message", "创建成功");
        response.put("data", skillService.toSkillDto(created));
        return response;
    }

    @GetMapping("/installed")
    public Map<String, Object> installed() {
        Integer userId = currentUserService.getCurrentUserId();
        if (userId == null) {
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("code", 0);
            response.put("data", List.of());
            return response;
        }
        List<Skill> skills = skillService.listInstalledSkills(userId);
        List<Map<String, Object>> data = skills.stream()
            .map(skillService::toSkillDto)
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
    public Map<String, Object> uploadByPackage(
            @RequestParam(name = "file") @NotNull(message = "file不能为空") MultipartFile file) {
        Integer userId = currentUserService.getCurrentUserId();
        if (userId == null) {
            return error(401, "请先登录");
        }
        String ownerName = currentUserService.getCurrentUsernameOrDefault(userId);
        try {
            Skill skill = skillPackageService.processUpload(
                file, userId, ownerName, currentUserService.isAdmin());
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("code", 0);
            response.put("message", "上传成功");
            response.put("data", skillService.toSkillDto(skill));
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
    public Map<String, Object> parsePackage(
            @RequestParam(name = "file") @NotNull(message = "file不能为空") MultipartFile file) {
        try {
            Skill skill = skillPackageService.parseSkillPackage(file);
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("code", 0);
            response.put("data", skillService.toSkillDto(skill));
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
    public Map<String, Object> files(@Positive @PathVariable Long id) {
        List<SkillFile> files = skillPackageService.listFiles(id);
        List<Map<String, Object>> data = files.stream()
            .map(skillService::toFileDto)
            .toList();
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 0);
        response.put("data", data);
        return response;
    }

    /**
     * 下载 Skill 压缩包: ZIP 打包与文件名拼装下沉到 SkillPackageService.buildSkillPackageDownload,
     * Controller 仅负责把结果包装为 ResponseEntity。
     */
    @GetMapping("/{id}/download")
    public ResponseEntity<ByteArrayResource> download(@Positive @PathVariable Long id) {
        SkillPackageDownload pkg;
        try {
            pkg = skillPackageService.buildSkillPackageDownload(id);
        } catch (IOException e) {
            return ResponseEntity.internalServerError().build();
        }
        if (pkg == null) {
            return ResponseEntity.notFound().build();
        }
        byte[] zipBytes = pkg.getData();
        String fileName = pkg.getFileName();
        String encodedName = URLEncoder.encode(fileName, StandardCharsets.UTF_8);
        String contentDisposition = "attachment; filename=\"" + fileName + "\"; filename*=UTF-8''" + encodedName;

        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition)
            .contentType(MediaType.APPLICATION_OCTET_STREAM)
            .contentLength(zipBytes.length)
            .body(new ByteArrayResource(zipBytes));
    }

    private Map<String, Object> error(int code, String message) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("code", code);
        resp.put("message", message);
        return resp;
    }
}
