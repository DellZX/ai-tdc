package com.aitdc.controller.chat;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.aitdc.model.ChatAttachment;
import com.aitdc.service.document.ChatAttachmentService;
import com.aitdc.service.document.FastdfsStorageService;
import com.aitdc.service.permission.CurrentUserService;
import com.aitdc.vo.ChatAttachmentUploadVo;

/**
 * 对话附件 Controller：用户上传附件 + AI 生成文档（Word/Excel/PDF）下载。
 *
 * <p>鉴权：ai_td_chat_attachment 按 user_id 归属，下载时校验
 * 当前登录用户与附件归属一致，防止水平越权下载他人文件。</p>
 *
 * <p>文件本体存 FastDFS，接口从 FastDFS 拉流代理转发，
 * 不直接暴露 FastDFS 域名给前端。</p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Validated
@RestController
@RequestMapping("/ai-tdc/chat/attachments")
public class AttachmentController {

    /** 各文件类型对应的 Content-Type 与图标语义 */
    private static final String CONTENT_TYPE_DOCX =
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    private static final String CONTENT_TYPE_XLSX =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String CONTENT_TYPE_PDF = "application/pdf";

    private final ChatAttachmentService attachmentService;
    private final FastdfsStorageService fastdfsStorageService;
    private final CurrentUserService currentUserService;

    public AttachmentController(ChatAttachmentService attachmentService,
                                FastdfsStorageService fastdfsStorageService,
                                CurrentUserService currentUserService) {
        this.attachmentService = attachmentService;
        this.fastdfsStorageService = fastdfsStorageService;
        this.currentUserService = currentUserService;
    }

    /**
     * 用户上传附件：白名单校验后存 FastDFS 并落库（source=user_upload）。
     *
     * <p>前端拿到 id 后随发送消息的 attachmentIds 回传，
     * 由后端在对话主流程中注入上下文。</p>
     *
     * @param file      上传的文件（大小上限由 multipart 配置兜底）
     * @param sessionId 会话 id（可为空，表示会话创建前上传）
     * @return 附件元数据（含下载代理地址）
     */
    @PostMapping("/upload")
    public ChatAttachmentUploadVo upload(
            @NotNull(message = "上传文件不能为空") MultipartFile file,
            @RequestParam(name = "session_id", required = false) @Size(max = 128) String sessionId) throws IOException {

        Integer userId = currentUserService.getCurrentUserId();
        if (userId == null) {
            throw new IllegalStateException("未登录，无法上传附件");
        }

        ChatAttachment attachment = attachmentService.uploadUserAttachment(file, sessionId, userId.longValue());

        ChatAttachmentUploadVo vo = new ChatAttachmentUploadVo();
        vo.setId(attachment.getId());
        vo.setFileName(attachment.getFileName());
        vo.setFileType(attachment.getFileType());
        vo.setFileSize(attachment.getFileSize());
        // 下载走后端代理接口，不暴露 FastDFS 域名
        vo.setDownloadUrl("/ai-tdc/chat/attachments/" + attachment.getId() + "/download");
        return vo;
    }

    /**
     * 下载附件文件。
     *
     * @param id 附件 id
     * @return 文件流（带 Content-Disposition 文件名）；无权限或文件丢失返回 404/403
     */
    @GetMapping("/{id}/download")
    public ResponseEntity<?> download(@PathVariable Long id) {
        Integer userId = currentUserService.getCurrentUserId();
        if (userId == null) {
            return ResponseEntity.status(401).body("未登录，无法下载附件");
        }

        // 归属校验：附件必须属于当前用户
        ChatAttachment attachment = attachmentService.getAttachmentForUser(id, userId.longValue());
        if (attachment == null) {
            return ResponseEntity.status(403).body("无权访问该附件或附件不存在");
        }

        try {
            // 从 FastDFS 打开下载流代理转发（流式，不把大文件全量读入内存）
            InputStreamResource resource = new InputStreamResource(
                    fastdfsStorageService.downloadStream(attachment.getFilePath()));
            String encodedFileName = URLEncoder.encode(attachment.getFileName(), StandardCharsets.UTF_8)
                    .replace("+", "%20");

            ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION,
                            "attachment; filename*=UTF-8''" + encodedFileName)
                    .contentType(MediaType.parseMediaType(resolveContentType(attachment.getFileType())));
            // Content-Length 用库里的文件大小；缺失时走 chunked 传输（下载仍正常，仅无进度条总长）
            if (attachment.getFileSize() != null && attachment.getFileSize() > 0) {
                builder.contentLength(attachment.getFileSize());
            }
            return builder.body(resource);
        } catch (Exception e) {
            return ResponseEntity.status(500).body("附件读取失败：" + e.getMessage());
        }
    }

    /** 按文件类型映射 Content-Type */
    private String resolveContentType(String fileType) {
        return switch (fileType == null ? "" : fileType) {
            case "docx" -> CONTENT_TYPE_DOCX;
            case "xlsx" -> CONTENT_TYPE_XLSX;
            case "pdf" -> CONTENT_TYPE_PDF;
            default -> MediaType.APPLICATION_OCTET_STREAM_VALUE;
        };
    }
}
