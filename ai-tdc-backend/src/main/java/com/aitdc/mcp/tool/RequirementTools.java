package com.aitdc.mcp.tool;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.config.FeishuConfig;
import com.aitdc.context.AuthContextHolder;
import com.aitdc.context.ChatContextHolder;
import com.aitdc.mapper.RequirementRecordMapper;
import com.aitdc.model.RequirementRecord;
import com.aitdc.service.feishu.FeishuService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * 需求提交工具集（requirement-mining 预设专用）。
 *
 * <p>悬浮球「提需求/提Bug」功能点的会话出口：需求澄清 agent 与用户
 * 多轮对话收敛出需求卡后，调用 submit_requirement 把需求卡写入
 * 飞书多维表格（研发经理审批入口），同时在本地落一条镜像记录
 * （ai_td_requirement_record），供二期审批状态轮询与驳回续聊锚定。</p>
 *
 * <p>上下文来源：提交人/会话 id 由 ToolCallbackEventWrapper 注入的
 * ThreadLocal 提供（与 DocumentTools 同机制），工具参数只承载需求卡内容。</p>
 *
 * @author ai-tdc
 * @date 2026-10-21
 */
@Component
public class RequirementTools {

    private static final Logger log = LoggerFactory.getLogger(RequirementTools.class);

    /** 需求卡字段长度上限（与表字段及提示词约束对齐） */
    private static final int TITLE_MAX = 200;

    private final FeishuConfig feishuConfig;
    private final FeishuService feishuService;
    private final RequirementRecordMapper requirementRecordMapper;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public RequirementTools(FeishuConfig feishuConfig,
                            FeishuService feishuService,
                            RequirementRecordMapper requirementRecordMapper) {
        this.feishuConfig = feishuConfig;
        this.feishuService = feishuService;
        this.requirementRecordMapper = requirementRecordMapper;
    }

    @Tool(description = "提交需求卡或缺陷单（唯一提交出口，需求澄清流程专用）。"
            + "只有当用户已明确确认需求卡内容完整无误后才允许调用；调用前必须先向用户复述完整需求卡并获得认可。"
            + "参数：title（标题，30字以内概括）、category（类别：requirement=新需求 / bug=缺陷，按用户意图判断）、"
            + "background（背景：用户是谁、遇到什么问题、为什么需要）、"
            + "scenario（使用场景：用户期望的具体操作路径与效果）、"
            + "acceptance（验收标准：逐条列出可验证的标准，至少1条）。"
            + "提交成功后需求单进入飞书多维表格等待研发经理审批，请告知用户后续会有飞书通知审批结果。")
    public String submitRequirement(
            @ToolParam(description = "标题，30字以内概括需求或缺陷") String title,
            @ToolParam(description = "类别：requirement=新需求 / bug=缺陷") String category,
            @ToolParam(description = "背景：用户是谁、遇到什么问题、为什么需要") String background,
            @ToolParam(description = "使用场景：用户期望的具体操作路径与效果") String scenario,
            @ToolParam(description = "验收标准：逐条列出可验证的标准，至少1条") String acceptance) {
        try {
            // 入参校验：字段完整 + 长度收敛，缺验收标准的需求不收
            String error = validate(title, background, scenario, acceptance);
            if (error != null) {
                return buildErrorJson(error);
            }
            String normalizedCategory = "bug".equalsIgnoreCase(category) ? "bug" : "requirement";

            // 上下文：提交人与会话 id 由工具调用框架注入（Reactor 异步线程下不丢）
            String userEmail = AuthContextHolder.getUserEmail();
            String sessionId = ChatContextHolder.getSessionId();
            if (userEmail == null || sessionId == null) {
                log.warn("submit_requirement missing context: email={}, sessionId={}", userEmail, sessionId);
                return buildErrorJson("会话上下文缺失，无法确定提交人，请重新发起需求提交");
            }

            // 配置校验：多维表格未配置时给引导性错误（不影响会话继续）
            String appToken = feishuConfig.getBitable().getRequirementAppToken();
            String tableId = feishuConfig.getBitable().getRequirementTableId();
            if (appToken == null || appToken.isBlank() || tableId == null || tableId.isBlank()) {
                log.warn("submit_requirement blocked: feishu.bitable not configured");
                return buildErrorJson("需求提交通道未配置（管理员尚未关联审批表格），请告知用户稍后再试");
            }

            // 写飞书多维表格：字段名与审批表格列名一致，状态列置初始值
            Map<String, Object> fields = new LinkedHashMap<>();
            fields.put("标题", title);
            fields.put("类别", normalizedCategory);
            fields.put("背景", background);
            fields.put("使用场景", scenario);
            fields.put("验收标准", acceptance);
            fields.put("提交人", userEmail);
            fields.put("状态", "待审批");
            String recordId = feishuService.createBitableRecord(appToken, tableId, fields);

            // 本地镜像：二期审批轮询/驳回续聊的锚点
            RequirementRecord record = buildRecord(userEmail, sessionId, normalizedCategory,
                    title, background, scenario, acceptance, appToken, recordId);
            requirementRecordMapper.insert(record);

            log.info("Requirement submitted: recordId={}, category={}, title={}, user={}",
                    recordId, normalizedCategory, title, userEmail);
            return buildResultJson(recordId, normalizedCategory);
        } catch (IllegalArgumentException e) {
            return buildErrorJson(e.getMessage());
        } catch (Exception e) {
            log.error("Submit requirement failed: {}", e.getMessage(), e);
            return buildErrorJson("需求提交失败（飞书表格服务异常），请告知用户稍后重试");
        }
    }

    /** 入参校验：返回 null 表示通过，否则返回错误提示 */
    private String validate(String title, String background, String scenario, String acceptance) {
        if (title == null || title.isBlank()) {
            return "标题不能为空";
        }
        if (title.length() > TITLE_MAX) {
            return "标题长度不能超过 " + TITLE_MAX + " 字";
        }
        if (isBlank(background) || isBlank(scenario) || isBlank(acceptance)) {
            return "背景、使用场景、验收标准均不能为空；验收标准至少包含一条可验证的标准";
        }
        return null;
    }

    @Tool(description = "查询当前会话提交的需求单/缺陷单审批状态（只读）。"
            + "当用户询问「我的需求审批怎么样了」「之前提的单子通过没」「为什么被驳回」时使用，"
            + "返回本会话全部提交记录的状态（待审批/已通过/已驳回）与驳回理由。"
            + "无参数，按当前会话 id 查询。")
    public String getMyRequirementStatus() {
        String sessionId = ChatContextHolder.getSessionId();
        if (sessionId == null) {
            return buildErrorJson("会话上下文缺失，无法定位提交记录");
        }
        List<RequirementRecord> records = requirementRecordMapper.selectByConversationId(sessionId);
        if (records == null || records.isEmpty()) {
            return "{\"records\":[],\"message\":\"本会话尚未提交过需求单\"}";
        }

        try {
            StringBuilder sb = new StringBuilder("{\"records\":[");
            for (int i = 0; i < records.size(); i++) {
                RequirementRecord r = records.get(i);
                if (i > 0) {
                    sb.append(',');
                }
                ObjectNode node = objectMapper.createObjectNode();
                node.put("title", r.getTitle());
                node.put("category", r.getCategory());
                node.put("status", translateStatus(r.getStatus()));
                if (r.getRejectReason() != null && !r.getRejectReason().isBlank()) {
                    node.put("reject_reason", r.getRejectReason());
                }
                node.put("submitted_at", r.getCreatedAt() == null ? "" : r.getCreatedAt().toString());
                sb.append(node.toString());
            }
            sb.append("]}");
            return sb.toString();
        } catch (Exception e) {
            log.error("Query requirement status failed: sessionId={}", sessionId, e);
            return buildErrorJson("查询审批状态失败，请稍后重试");
        }
    }

    /** 状态码转中文（返回给模型的展示值） */
    private String translateStatus(String status) {
        return switch (status == null ? "" : status) {
            case RequirementRecord.STATUS_APPROVED -> "已通过";
            case RequirementRecord.STATUS_REJECTED -> "已驳回";
            default -> "待审批";
        };
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /** 组装本地镜像记录（字段一次性集中组装，状态恒为待审批） */
    private RequirementRecord buildRecord(String userEmail, String sessionId, String category,
                                          String title, String background, String scenario,
                                          String acceptance, String appToken, String recordId) {
        RequirementRecord record = new RequirementRecord();
        record.setUserEmail(userEmail);
        record.setConversationId(sessionId);
        record.setCategory(category);
        record.setTitle(title);
        record.setContent(buildContentJson(background, scenario, acceptance));
        record.setFeishuAppToken(appToken);
        record.setFeishuRecordId(recordId);
        record.setStatus(RequirementRecord.STATUS_PENDING);
        return record;
    }

    /** 需求卡正文 JSON：背景/场景/验收标准 */
    private String buildContentJson(String background, String scenario, String acceptance) {
        try {
            ObjectNode node = objectMapper.createObjectNode();
            node.put("background", background);
            node.put("scenario", scenario);
            node.put("acceptance", acceptance);
            return objectMapper.writeValueAsString(node);
        } catch (Exception e) {
            // 序列化兜底：极简拼接保证不因 JSON 异常丢提交
            return "{\"background\":\"" + background + "\",\"scenario\":\"" + scenario
                    + "\",\"acceptance\":\"" + acceptance + "\"}";
        }
    }

    /** 成功结果：精简 JSON（工具结果摘要只保留前 200 字符） */
    private String buildResultJson(String recordId, String category) {
        try {
            ObjectNode node = objectMapper.createObjectNode();
            node.put("submitted", true);
            node.put("record_id", recordId);
            node.put("category", category);
            node.put("status", "PENDING");
            node.put("message", "需求单已提交至审批表格，等待研发经理审批，结果将通过飞书通知用户");
            return objectMapper.writeValueAsString(node);
        } catch (Exception ignored) {
            return "{\"submitted\":true,\"record_id\":\"" + recordId + "\"}";
        }
    }

    /** 失败结果：结构化错误 JSON（模型据此向用户转述原因） */
    private String buildErrorJson(String message) {
        try {
            ObjectNode node = objectMapper.createObjectNode();
            node.put("submitted", false);
            node.put("error_message", message != null ? message : "未知错误");
            return objectMapper.writeValueAsString(node);
        } catch (Exception ignored) {
            return "{\"submitted\":false}";
        }
    }
}
