package com.aitdc.service.document;

import java.io.IOException;
import java.util.Locale;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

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
 * <p>来源分两类（source 列）：用户上传（user_upload，对话直接引用）与
 * AI 生成文档（ai_generated，工具产出），共用一张表、按 source 区分。</p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Service
public class ChatAttachmentService {

    private static final Logger log = LoggerFactory.getLogger(ChatAttachmentService.class);

    /** 用户上传附件来源标识 */
    public static final String SOURCE_USER_UPLOAD = "user_upload";

    /** AI 生成文档来源标识 */
    public static final String SOURCE_AI_GENERATED = "ai_generated";

    /** 用户上传允许的扩展名白名单：图片 / 文档 / 表格 / 文本与代码 */
    private static final Set<String> UPLOAD_ALLOWED_EXTS = Set.of(
            "png", "jpg", "jpeg", "webp", "gif",
            "pdf", "docx", "doc", "txt", "md",
            "csv", "xlsx", "xls", "json",
            "java", "py", "sql", "ts", "tsx", "js", "html", "css", "xml", "yml", "yaml");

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
     * @param source    来源：user_upload / ai_generated
     * @return 入库后的附件实体（含自增 id）
     */
    public ChatAttachment saveAttachment(String fileName, String fileType, byte[] bytes,
                                         String sessionId, String turnId, Long userId, String source) {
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
        attachment.setSource(source);
        chatAttachmentMapper.insert(attachment);

        log.info("Chat attachment saved to fastdfs: id={}, name={}, size={}, path={}, sessionId={}, source={}",
                attachment.getId(), safeName, bytes.length, fullPath, sessionId, source);
        return attachment;
    }

    /**
     * 保存用户上传附件：扩展名白名单校验后走通用存储链路（source=user_upload）。
     *
     * <p>大小上限由 spring.servlet.multipart 配置兜底，此处只做类型白名单校验。</p>
     *
     * @param file      前端上传的文件
     * @param sessionId 会话 id（可为 null，表示会话创建前上传）
     * @param userId    归属用户 id
     * @return 入库后的附件实体（含自增 id）
     * @throws IOException 读写文件失败
     * @throws IllegalArgumentException 扩展名不在白名单
     */
    public ChatAttachment uploadUserAttachment(MultipartFile file, String sessionId, Long userId)
            throws IOException {
        String fileName = file.getOriginalFilename() == null ? "未命名文件" : file.getOriginalFilename();
        String ext = extractExtension(fileName);
        if (!UPLOAD_ALLOWED_EXTS.contains(ext)) {
            throw new IllegalArgumentException("不支持的文件类型：" + ext);
        }
        return saveAttachment(fileName, ext, file.getBytes(), sessionId, null, userId, SOURCE_USER_UPLOAD);
    }

    /** 按主键 + 归属用户查询附件（下载鉴权入口）。 */
    public ChatAttachment getAttachmentForUser(Long id, Long userId) {
        ChatAttachment attachment = chatAttachmentMapper.selectById(id);
        if (attachment == null || attachment.getUserId() == null || userId == null
                || !attachment.getUserId().equals(userId)) {
            return null;
        }
        return attachment;
    }

    /**
     * 按 id 列表批量查询归属该用户的附件，返回顺序与入参一致。
     *
     * <p>越权/已删除/不存在的 id 自然过滤（SQL 归属校验），
     * 查询结果按入参顺序重排，保证模型上下文中附件顺序与用户上传顺序一致。</p>
     */
    public java.util.List<ChatAttachment> getAttachmentsForUser(java.util.List<Long> ids, Long userId) {
        if (ids == null || ids.isEmpty() || userId == null) {
            return java.util.List.of();
        }
        java.util.List<ChatAttachment> found = chatAttachmentMapper.selectByIds(ids, userId);
        if (found.size() <= 1) {
            return found;
        }
        // SQL IN 查询不保证顺序，按入参 id 顺序重排
        java.util.Map<Long, ChatAttachment> byId = found.stream()
                .collect(java.util.stream.Collectors.toMap(ChatAttachment::getId, a -> a, (a, b) -> a));
        return ids.stream().map(byId::get).filter(java.util.Objects::nonNull).toList();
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

    /**
     * 删会话联动清理：逻辑删除该会话归属用户的全部附件。
     *
     * <p>删除后下载接口立即失效（selectById 过滤 is_deleted），
     * FastDFS 本体由 AttachmentCleanupTask 到期统一清理。</p>
     *
     * @return 实际逻辑删除的附件数
     */
    public int clearSessionAttachments(String sessionId, Integer userId) {
        if (sessionId == null || sessionId.isBlank() || userId == null) {
            return 0;
        }
        int deleted = chatAttachmentMapper.markDeletedBySession(sessionId, userId.longValue());
        if (deleted > 0) {
            log.info("Session attachments cleared: sessionId={}, userId={}, count={}", sessionId, userId, deleted);
        }
        return deleted;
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

    /** 提取小写扩展名（不含点），无扩展名返回空串 */
    private String extractExtension(String fileName) {
        int dotIndex = fileName.lastIndexOf('.');
        if (dotIndex < 0 || dotIndex == fileName.length() - 1) {
            return "";
        }
        return fileName.substring(dotIndex + 1).toLowerCase(Locale.ROOT);
    }
}
