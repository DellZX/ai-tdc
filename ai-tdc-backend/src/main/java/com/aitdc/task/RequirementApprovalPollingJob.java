package com.aitdc.task;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.aitdc.config.FeishuConfig;
import com.aitdc.mapper.RequirementRecordMapper;
import com.aitdc.model.RequirementRecord;
import com.aitdc.service.feishu.FeishuService;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * 需求单审批状态轮询任务（二期）。
 *
 * <p>研发经理在飞书多维表格「AI-TDC 需求审批表」上修改状态单选
 * （待审批/通过/驳回），本任务轮询检测状态变化：</p>
 * <ul>
 *   <li>通过 → 本地镜像置 APPROVED，飞书通知提交人（四期 coding agent 的挂载点）</li>
 *   <li>驳回 → 本地镜像置 REJECTED 并回填驳回理由，飞书通知提交人（带理由）；
 *       用户可回到澄清会话让 AI 调 get_my_requirement_status 获取理由后修订重提</li>
 * </ul>
 *
 * <p>流程（四段分层）：①取 PENDING 镜像记录 → ②按 record_id 批量拉表格当前字段
 * → ③逐条判定状态变化并回写 → ④按提交人发飞书通知。单条通知失败仅告警不中断
 * 整批（状态已单向推进不会重复通知，用户仍可经会话查询兜底）。</p>
 *
 * @author ai-tdc
 * @date 2026-10-21
 */
@Component
public class RequirementApprovalPollingJob {

    private static final Logger log = LoggerFactory.getLogger(RequirementApprovalPollingJob.class);

    /** 单批拉取的记录数上限（飞书 batch_get 上限 1000，轮询场景远达不到） */
    private static final int BATCH_SIZE = 100;

    /** 审批表格「状态」单选的取值（与表格字段配置一致） */
    private static final String TABLE_STATUS_PENDING = "待审批";
    private static final String TABLE_STATUS_APPROVED = "通过";
    private static final String TABLE_STATUS_REJECTED = "驳回";

    /** 审批表格「驳回理由」文本字段名 */
    private static final String FIELD_STATUS = "状态";
    private static final String FIELD_REJECT_REASON = "驳回理由";
    /** 表格链接模板：通知里带表格入口，用户可直达查看 */
    private static final String TABLE_URL_TEMPLATE = "https://taihemusic.feishu.cn/base/%s";

    private final FeishuConfig feishuConfig;
    private final FeishuService feishuService;
    private final RequirementRecordMapper requirementRecordMapper;

    public RequirementApprovalPollingJob(FeishuConfig feishuConfig,
                                         FeishuService feishuService,
                                         RequirementRecordMapper requirementRecordMapper) {
        this.feishuConfig = feishuConfig;
        this.feishuService = feishuService;
        this.requirementRecordMapper = requirementRecordMapper;
    }

    /** 每 5 分钟轮询一次待审批需求单的表格状态 */
    @Scheduled(cron = "0 */5 * * * ?")
    public void pollApprovalStatus() {
        String appToken = feishuConfig.getBitable().getRequirementAppToken();
        String tableId = feishuConfig.getBitable().getRequirementTableId();
        if (appToken == null || appToken.isBlank() || tableId == null || tableId.isBlank()) {
            return;
        }

        List<RequirementRecord> pendingList = requirementRecordMapper.selectByStatus(
                RequirementRecord.STATUS_PENDING);
        if (pendingList.isEmpty()) {
            return;
        }
        log.info("Requirement approval polling: pendingCount={}", pendingList.size());

        // 分批拉取表格当前状态（record_id → 字段映射）
        for (List<RequirementRecord> batch : partition(pendingList, BATCH_SIZE)) {
            Map<String, Map<String, JsonNode>> records = fetchTableRecords(appToken, tableId, batch);
            if (records.isEmpty()) {
                continue;
            }
            for (RequirementRecord record : batch) {
                processRecord(record, records.get(record.getFeishuRecordId()));
            }
        }
    }

    /** 拉取一批记录的表格字段，异常时返回空（下轮重试），不中断其他批次 */
    private Map<String, Map<String, JsonNode>> fetchTableRecords(
            String appToken, String tableId, List<RequirementRecord> batch) {
        try {
            List<String> recordIds = batch.stream()
                    .map(RequirementRecord::getFeishuRecordId)
                    .toList();
            return feishuService.getBitableRecords(appToken, tableId, recordIds);
        } catch (Exception e) {
            log.warn("Fetch bitable records failed, skip batch this round: {}", e.getMessage());
            return Map.of();
        }
    }

    /** 单条判定：状态未变化跳过；通过/驳回则回写镜像并发飞书通知 */
    private void processRecord(RequirementRecord record, Map<String, JsonNode> fields) {
        if (fields == null) {
            // 表格记录被物理删除（异常情况）：保持 PENDING 并告警，人工介入
            log.warn("Requirement record missing in bitable: localId={}, recordId={}",
                    record.getId(), record.getFeishuRecordId());
            return;
        }

        String tableStatus = extractText(fields.get(FIELD_STATUS));
        if (TABLE_STATUS_APPROVED.equals(tableStatus)) {
            updateStatusAndNotify(record, RequirementRecord.STATUS_APPROVED, null);
        } else if (TABLE_STATUS_REJECTED.equals(tableStatus)) {
            String reason = extractText(fields.get(FIELD_REJECT_REASON));
            updateStatusAndNotify(record, RequirementRecord.STATUS_REJECTED,
                    reason == null || reason.isBlank() ? "审批人未填写驳回理由" : reason);
        }
        // 待审批 / 未识别的取值：跳过，下轮再看
    }

    /** 状态回写（仅 PENDING 可推进，防并发重复）+ 飞书通知提交人 */
    private void updateStatusAndNotify(RequirementRecord record, String status, String rejectReason) {
        int updated = requirementRecordMapper.updateApprovalResult(record.getId(), status, rejectReason);
        if (updated == 0) {
            return;
        }
        log.info("Requirement approval updated: localId={}, recordId={}, status={}, reason={}",
                record.getId(), record.getFeishuRecordId(), status, rejectReason);

        try {
            String tableUrl = String.format(TABLE_URL_TEMPLATE,
                    feishuConfig.getBitable().getRequirementAppToken());
            String text;
            if (RequirementRecord.STATUS_APPROVED.equals(status)) {
                text = "你提交的需求单《" + record.getTitle() + "》已审批通过。\n查看详情：" + tableUrl;
            } else {
                text = "你提交的需求单《" + record.getTitle() + "》被驳回。\n驳回理由："
                        + rejectReason + "\n可回到 AI 对话（提需求入口）继续沟通，修订后重新提交。\n查看详情：" + tableUrl;
            }
            // 按提交人邮箱直发（与 Skill 推送同一链路）；失败仅告警，状态已推进不会重复发
            feishuService.sendTextMessage("email", record.getUserEmail(), text);
        } catch (Exception e) {
            log.warn("Send approval notification failed: localId={}, user={}, error={}",
                    record.getId(), record.getUserEmail(), e.getMessage());
        }
    }

    /**
     * 提取 Bitable 字段的纯文本值。
     * 兼容三种返回结构：字符串（单选旧版）、{text:"..."} 对象（单选新版）、
     * [{type:"text", text:"..."}] 数组（文本富文本）。
     */
    private String extractText(JsonNode field) {
        if (field == null || field.isNull()) {
            return null;
        }
        if (field.isTextual()) {
            return field.asText();
        }
        if (field.isObject()) {
            return field.path("text").asText(null);
        }
        if (field.isArray()) {
            StringBuilder sb = new StringBuilder();
            for (JsonNode seg : field) {
                String segText = seg.path("text").asText("");
                sb.append(segText);
            }
            return sb.toString();
        }
        return null;
    }

    /** 简单分批（轮询量级小，不做复杂滑动窗口） */
    private List<List<RequirementRecord>> partition(List<RequirementRecord> list, int size) {
        List<List<RequirementRecord>> parts = new ArrayList<>();
        for (int i = 0; i < list.size(); i += size) {
            parts.add(list.subList(i, Math.min(i + size, list.size())));
        }
        return parts;
    }
}
