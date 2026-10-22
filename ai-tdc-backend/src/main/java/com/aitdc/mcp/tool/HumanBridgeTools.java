package com.aitdc.mcp.tool;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.context.AuthContextHolder;
import com.aitdc.context.ChatContextHolder;
import com.aitdc.mapper.FabActionMapper;
import com.aitdc.model.FabAction;
import com.aitdc.service.feishu.FeishuService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * 人工桥接工具集（human-bridge 预设专用，三期）。
 *
 * <p>悬浮球「找产品/找研发」功能点的会话出口：AI 与用户多轮汇总出
 * 咨询问题清单并确认后，调用 bridge_to_human 一站式完成：</p>
 * <ol>
 *   <li>读功能点配置（fab_action.action_config.targetUserEmails，后端权威，AI 不填目标人）</li>
 *   <li>建群（群名 [TDC-AI] {用户邮箱前缀}-{主题}，机器人自动在群）</li>
 *   <li>拉人：提问用户 + 配置的目标人</li>
 *   <li>AI 以机器人身份在群里发出问题清单与背景说明</li>
 * </ol>
 *
 * <p>功能点 key 由会话上下文（ChatContextHolder.FAB_ACTION_KEY）提供，
 * 由 ToolCallbackEventWrapper 在工具调用线程注入。</p>
 *
 * @author ai-tdc
 * @date 2026-10-21
 */
@Component
public class HumanBridgeTools {

    private static final Logger log = LoggerFactory.getLogger(HumanBridgeTools.class);

    private final FeishuService feishuService;
    private final FabActionMapper fabActionMapper;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public HumanBridgeTools(FeishuService feishuService, FabActionMapper fabActionMapper) {
        this.feishuService = feishuService;
        this.fabActionMapper = fabActionMapper;
    }

    @Tool(description = "创建飞书咨询群并把相关人员拉到一起（唯一建群出口，找人流程专用）。"
            + "只有当用户已明确确认咨询问题清单后才允许调用。"
            + "参数：topic（咨询主题，10字以内，用于群名）、"
            + "questionList（问题清单，每条一个独立问题，来自与用户汇总确认的内容）、"
            + "background（背景说明：用户是谁、想解决什么，让被咨询人无需上下文即可理解）。"
            + "调用后系统自动建群、拉入你服务的用户与对应的产品/研发人员，并发送问题清单；"
            + "成功后把群名告知用户即可。")
    public String bridgeToHuman(
            @ToolParam(description = "咨询主题，10字以内，用于群名") String topic,
            @ToolParam(description = "问题清单 JSON 数组字符串，每条一个独立问题，如 '[\"xxx接口的口径是什么\",\"能否支持按周筛选\"]'") String questionList,
            @ToolParam(description = "背景说明：用户是谁、想解决什么") String background) {
        try {
            String error = validate(topic, questionList, background);
            if (error != null) {
                return buildErrorJson(error);
            }

            // 上下文：提问用户（同时进群）与功能点 key（定位目标人配置）
            String userEmail = AuthContextHolder.getUserEmail();
            String fabActionKey = ChatContextHolder.getFabActionKey();
            if (userEmail == null) {
                return buildErrorJson("会话上下文缺失，无法确定提问用户");
            }

            // 读功能点配置：目标人邮箱（后端权威，AI 不经手）
            List<String> targetEmails = resolveTargetEmails(fabActionKey);
            if (targetEmails == null) {
                return buildErrorJson("未找到功能点配置（fabActionKey=" + fabActionKey
                        + "），请联系管理员检查悬浮球功能点的目标人设置");
            }
            if (targetEmails.isEmpty()) {
                return buildErrorJson("该功能点未配置目标人（targetUserEmails 为空），请联系管理员在悬浮球管理中配置");
            }

            // 邮箱 → open_id（提问人 + 目标人一起查；查不到的如实报错）
            Set<String> allEmails = new LinkedHashSet<>();
            allEmails.add(userEmail);
            allEmails.addAll(targetEmails);
            Map<String, String> emailToOpenId = feishuService.getOpenIdsByEmails(new ArrayList<>(allEmails));
            List<String> missing = allEmails.stream()
                    .filter(e -> !emailToOpenId.containsKey(e)).toList();
            if (!missing.isEmpty()) {
                return buildErrorJson("以下人员无法在飞书找到（检查邮箱是否正确）：" + String.join(", ", missing));
            }

            // 建群：[TDC-AI] {用户邮箱前缀}-{主题}
            String groupName = "[TDC-AI] " + userEmail.substring(0, userEmail.indexOf('@')) + "-" + topic;
            String chatId = feishuService.createGroup(groupName);

            // 拉人：提问用户 + 目标人
            List<String> memberIds = allEmails.stream().map(emailToOpenId::get).toList();
            feishuService.addGroupMembers(chatId, memberIds);

            // AI 以机器人身份发起问题（被咨询人无需上下文即可接手）
            List<String> questions = parseQuestions(questionList);
            feishuService.sendGroupTextMessage(chatId, buildOpeningMessage(userEmail, background, questions));

            log.info("Human bridge group created: group={}, user={}, targets={}, chatId={}",
                    groupName, userEmail, targetEmails, chatId);
            return buildResultJson(groupName, targetEmails);
        } catch (Exception e) {
            log.error("Bridge to human failed: {}", e.getMessage(), e);
            return buildErrorJson("建群失败（飞书服务异常），请告知用户稍后重试");
        }
    }

    /** 入参校验：返回 null 表示通过 */
    private String validate(String topic, String questionList, String background) {
        if (topic == null || topic.isBlank()) {
            return "咨询主题不能为空";
        }
        if (background == null || background.isBlank()) {
            return "背景说明不能为空";
        }
        if (parseQuestions(questionList).isEmpty()) {
            return "问题清单不能为空";
        }
        return null;
    }

    /** 解析问题清单 JSON 数组（非法 JSON 返回空列表，由校验层报错） */
    private List<String> parseQuestions(String questionList) {
        List<String> questions = new ArrayList<>();
        if (questionList == null || questionList.isBlank()) {
            return questions;
        }
        try {
            JsonNode arr = objectMapper.readTree(questionList);
            if (arr.isArray()) {
                for (JsonNode q : arr) {
                    String text = q.asText("");
                    if (!text.isBlank()) {
                        questions.add(text.trim());
                    }
                }
            }
        } catch (Exception ignored) {
            // 非法 JSON 由上层校验统一报错
        }
        return questions;
    }

    /** 从功能点配置读目标人邮箱；功能点不存在/配置非法返回 null，未配置目标人返回空列表 */
    private List<String> resolveTargetEmails(String fabActionKey) {
        if (fabActionKey == null || fabActionKey.isBlank()) {
            return null;
        }
        FabAction action = fabActionMapper.selectByKey(fabActionKey);
        if (action == null || action.getActionConfig() == null) {
            return null;
        }
        try {
            JsonNode config = objectMapper.readTree(action.getActionConfig());
            List<String> emails = new ArrayList<>();
            for (JsonNode e : config.path("targetUserEmails")) {
                String email = e.asText("").trim();
                if (!email.isBlank()) {
                    emails.add(email);
                }
            }
            return emails;
        } catch (Exception e) {
            log.warn("Parse fab action config failed: key={}", fabActionKey, e);
            return null;
        }
    }

    /** 群内首条消息：被咨询人视角自包含（谁在问、为什么问、问什么） */
    private String buildOpeningMessage(String userEmail, String background, List<String> questions) {
        StringBuilder msg = new StringBuilder();
        msg.append("大家好，我是 AI-TDC 助手。").append(userEmail).append(" 有以下问题需要咨询，已代为整理：\n\n");
        msg.append("【背景】").append(background).append("\n\n【问题清单】\n");
        for (int i = 0; i < questions.size(); i++) {
            msg.append(i + 1).append(". ").append(questions.get(i)).append('\n');
        }
        msg.append("\n请各位基于以上问题直接在群里解答，谢谢！");
        return msg.toString();
    }

    /** 成功结果：精简 JSON */
    private String buildResultJson(String groupName, List<String> targetEmails) {
        try {
            ObjectNode node = objectMapper.createObjectNode();
            node.put("bridged", true);
            node.put("group_name", groupName);
            node.put("member_count", targetEmails.size() + 1);
            node.put("message", "咨询群已创建并已发出问题清单");
            return objectMapper.writeValueAsString(node);
        } catch (Exception ignored) {
            return "{\"bridged\":true,\"group_name\":\"" + groupName + "\"}";
        }
    }

    /** 失败结果：结构化错误 JSON */
    private String buildErrorJson(String message) {
        try {
            ObjectNode node = objectMapper.createObjectNode();
            node.put("bridged", false);
            node.put("error_message", message != null ? message : "未知错误");
            return objectMapper.writeValueAsString(node);
        } catch (Exception ignored) {
            return "{\"bridged\":false}";
        }
    }
}
