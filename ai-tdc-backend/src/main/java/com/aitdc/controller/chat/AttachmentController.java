package com.aitdc.controller.chat;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.model.ChatAttachment;
import com.aitdc.service.document.ChatAttachmentService;
import com.aitdc.service.document.FastdfsStorageService;
import com.aitdc.service.permission.CurrentUserService;

/**
 * 对话附件 Controller：提供 AI 生成文档（Word/Excel/PDF）的下载能力。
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
            // 从 FastDFS 拉取文件内容代理转发
            byte[] content = fastdfsStorageService.download(attachment.getFilePath());
            String encodedFileName = URLEncoder.encode(attachment.getFileName(), StandardCharsets.UTF_8)
                    .replace("+", "%20");

            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION,
                            "attachment; filename*=UTF-8''" + encodedFileName)
                    .contentType(MediaType.parseMediaType(resolveContentType(attachment.getFileType())))
                    .contentLength(content.length)
                    .body(new ByteArrayResource(content));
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
