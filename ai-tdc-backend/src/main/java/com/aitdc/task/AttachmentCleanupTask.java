package com.aitdc.task;

import java.time.LocalDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.aitdc.config.DocumentProperties;
import com.aitdc.mapper.ChatAttachmentMapper;
import com.aitdc.model.ChatAttachment;
import com.aitdc.service.document.FastdfsStorageService;

/**
 * 对话附件超期清理定时任务。
 *
 * <p>背景：AI 生成的文档附件存 FastDFS（与 center-data 共用集群），
 * 对话附件属于临时产物，按保留天数（默认 30 天，可配
 * {@code ai.tdc.document.retention-days}）到期自动清理。</p>
 *
 * <p>流程：①组装截止时间 → ②分批查询超期附件 → ③逐条删 FastDFS 文件
 * 并逻辑删除记录（同一条链路逐条处理，删除失败仅告警不中断整批，
 * 记录仍逻辑删除避免死循环重试，残留文件凭 warn 日志人工处理）。</p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Component
public class AttachmentCleanupTask {

    private static final Logger log = LoggerFactory.getLogger(AttachmentCleanupTask.class);

    /** 单批查询条数：附件表量级小，500 足够 */
    private static final int BATCH_SIZE = 500;

    private final DocumentProperties documentProperties;
    private final ChatAttachmentMapper chatAttachmentMapper;
    private final FastdfsStorageService fastdfsStorageService;

    public AttachmentCleanupTask(DocumentProperties documentProperties,
                                 ChatAttachmentMapper chatAttachmentMapper,
                                 FastdfsStorageService fastdfsStorageService) {
        this.documentProperties = documentProperties;
        this.chatAttachmentMapper = chatAttachmentMapper;
        this.fastdfsStorageService = fastdfsStorageService;
    }

    /** 每天凌晨 3:30 执行（避开整点任务高峰） */
    @Scheduled(cron = "0 30 3 * * ?")
    public void cleanupExpiredAttachments() {
        LocalDateTime cutoffTime = buildCutoffTime();
        int total = 0;

        // 分批循环：已处理记录逻辑删除后不再命中查询，天然游标推进
        while (true) {
            List<ChatAttachment> expired = chatAttachmentMapper.selectExpired(cutoffTime, BATCH_SIZE);
            if (expired.isEmpty()) {
                break;
            }

            for (ChatAttachment attachment : expired) {
                removeAttachment(attachment);
            }

            total += expired.size();
            if (expired.size() < BATCH_SIZE) {
                break;
            }
        }

        // 无清理量的日常执行不打 info，避免日志噪音
        if (total > 0) {
            log.info("Attachment cleanup finished: removed={} records, retentionDays={}, cutoff={}",
                    total, documentProperties.getRetentionDays(), cutoffTime);
        }
    }

    /** 组装截止时间：当前时间往前推保留天数 */
    private LocalDateTime buildCutoffTime() {
        return LocalDateTime.now().minusDays(documentProperties.getRetentionDays());
    }

    /**
     * 删除单个附件：先删 FastDFS 文件，再逻辑删除记录。
     * 文件删除失败时仍逻辑删除（防死循环），warn 记录路径供人工处理。
     */
    private void removeAttachment(ChatAttachment attachment) {
        try {
            fastdfsStorageService.delete(attachment.getFilePath());
        } catch (Exception e) {
            log.warn("FastDFS file delete failed, skip and mark record deleted anyway: "
                            + "id={}, path={}, error={}",
                    attachment.getId(), attachment.getFilePath(), e.getMessage());
        }

        chatAttachmentMapper.markDeleted(attachment.getId());
    }
}
