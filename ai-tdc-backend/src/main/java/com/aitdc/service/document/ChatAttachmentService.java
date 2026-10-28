package com.aitdc.service.document;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.aitdc.mapper.ChatAttachmentMapper;
import com.aitdc.model.ChatAttachment;

/**
 * 对话附件存储服务：把文档字节上传 FastDFS 并写入 ai_td_chat_attachment 元数据。
 *
 * <p>存储链路：文件本体在 FastDFS（与 center-data 共用集群），
 * file_path 列存 FastDFS 全路径（{@code /group1/M00/...}）；
 * 下载走后端代理接口按 user_id 鉴权后从 FastDFS 拉流，
 * 不直接暴露 FastDFS 域名，附件归属可控。</p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Service
public class ChatAttachmentService {

    private static final Logger log = LoggerFactory.getLogger(ChatAttachmentService.class);

    private final FastdfsStorageService fastdfsStorageService;
    private final ChatAttachmentMapper chatAttachmentMapper;

    public ChatAttachmentService(FastdfsStorageService fastdfsStorageService,
                                 ChatAttachmentMapper chatAttachmentMapper) {
        this.fastdfsStorageService = fastdfsStorageService;
        this.chatAttachmentMapper = chatAttachmentMapper;
    }

    /**
     * 保存附件：上传 FastDFS + 元数据入库。
     *
     * @param fileName  展示文件名（含扩展名，入库前清洗非法字符）
     * @param fileType  文件类型（docx/xlsx/pdf，同时作为存储扩展名）
     * @param bytes     文件内容
     * @param sessionId 会话 id（可为 null）
     * @param turnId    单轮 id（可为 null）
     * @param userId    归属用户 id
     * @return 入库后的附件实体（含自增 id）
     */
    public ChatAttachment saveAttachment(String fileName, String fileType, byte[] bytes,
                                         String sessionId, String turnId, Long userId) {
        // 文件名清洗：去掉路径分隔符与控制字符，防展示名注入
        String safeName = sanitizeFileName(fileName, fileType);

        // 上传 FastDFS，返回 /group/M00/... 全路径
        String fullPath = fastdfsStorageService.upload(bytes, fileType);

        ChatAttachment attachment = new ChatAttachment();
        attachment.setSessionId(sessionId);
        attachment.setTurnId(turnId);
        attachment.setUserId(userId);
        attachment.setFileName(safeName);
        attachment.setFileType(fileType);
        attachment.setFilePath(fullPath);
        attachment.setFileSize((long) bytes.length);
        attachment.setStatus("success");
        chatAttachmentMapper.insert(attachment);

        log.info("Chat attachment saved to fastdfs: id={}, name={}, size={}, path={}, sessionId={}",
                attachment.getId(), safeName, bytes.length, fullPath, sessionId);
        return attachment;
    }

    /**
     * 按主键 + 归属用户查询附件（下载鉴权入口）。
     *
     * @return 附件实体；不存在或不属于该用户时返回 null
     */
    public ChatAttachment getAttachmentForUser(Long id, Long userId) {
        ChatAttachment attachment = chatAttachmentMapper.selectById(id);
        if (attachment == null || attachment.getUserId() == null || userId == null
                || !attachment.getUserId().equals(userId)) {
            return null;
        }
        return attachment;
    }

    /**
     * 查询会话下归属该用户的未删除附件(最近优先)。
     *
     * <p>供构建模型上下文时注入"本会话已生成附件清单":附件事实以 DB 为准,
     * 历史压缩摘要可能丢失附件信息,导致模型凭印象宣称"已生成"却给不出真实附件。</p>
     *
     * @param sessionId 会话 id
     * @param userId    用户 id
     * @param limit     最多返回条数
     */
    public java.util.List<ChatAttachment> listSessionAttachments(String sessionId, Long userId, int limit) {
        if (sessionId == null || sessionId.isBlank() || userId == null) {
            return java.util.List.of();
        }
        return chatAttachmentMapper.selectBySession(sessionId, userId, limit);
    }

    /** 文件名清洗：去除路径分隔符与非法字符，限长 100，空则用默认名 */
    private String sanitizeFileName(String fileName, String fileType) {
        String cleaned = fileName == null ? "" : fileName.replaceAll("[\\\\/:*?\"<>|\\r\\n]", "").trim();
        if (cleaned.isEmpty()) {
            cleaned = "AI文档";
        }
        if (cleaned.length() > 100) {
            cleaned = cleaned.substring(0, 100);
        }
        // 统一补齐扩展名，保证前端下载时类型正确
        String dotExt = "." + fileType;
        return cleaned.toLowerCase().endsWith(dotExt) ? cleaned : cleaned + dotExt;
    }
}
