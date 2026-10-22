package com.aitdc.service.feishu;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import com.aitdc.config.FeishuConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 飞书消息服务。
 *
 * <p>核心能力:</p>
 * <ul>
 *   <li>获取 tenant_access_token(内存缓存,提前 5 分钟刷新)</li>
 *   <li>发送文本消息到指定用户(open_id / email)</li>
 *   <li>发送交互卡片消息</li>
 * </ul>
 *
 * <p>典型场景:Skill 执行完成后,将结果推送到用户飞书。</p>
 *
 * @author ai-tdc
 * @date 2026-07-14
 */
@Service
public class FeishuService {

    private static final Logger log = LoggerFactory.getLogger(FeishuService.class);
    private static final int TOKEN_REFRESH_BUFFER_SECONDS = 300;

    private final FeishuConfig feishuConfig;
    private final RestClient feishuRestClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private volatile String cachedToken;
    private volatile Instant tokenExpireAt = Instant.EPOCH;

    public FeishuService(FeishuConfig feishuConfig,
                        @Qualifier("feishuRestClient") RestClient feishuRestClient) {
        this.feishuConfig = feishuConfig;
        this.feishuRestClient = feishuRestClient;
    }

    /**
     * 获取飞书 tenant_access_token(带缓存)。
     *
     * @return tenant access token
     */
    public String getTenantAccessToken() {
        if (cachedToken != null && Instant.now().isBefore(tokenExpireAt)) {
            return cachedToken;
        }
        synchronized (this) {
            if (cachedToken != null && Instant.now().isBefore(tokenExpireAt)) {
                return cachedToken;
            }
            Map<String, String> body = Map.of(
                "app_id", feishuConfig.getAppId(),
                "app_secret", feishuConfig.getAppSecret()
            );
            try {
                String resp = feishuRestClient.post()
                    .uri("/open-apis/auth/v3/tenant_access_token/internal")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);
                JsonNode node = objectMapper.readTree(resp);
                int code = node.path("code").asInt(-1);
                if (code != 0) {
                    throw new IllegalStateException(
                        "获取飞书 token 失败: code=" + code + ", msg=" + node.path("msg").asText());
                }
                cachedToken = node.path("tenant_access_token").asText();
                int expire = node.path("expire").asInt(7200);
                tokenExpireAt = Instant.now().plusSeconds(expire - TOKEN_REFRESH_BUFFER_SECONDS);
                log.info("飞书 tenant_access_token 已刷新,有效期 {} 秒", expire);
                return cachedToken;
            } catch (Exception e) {
                log.error("获取飞书 tenant_access_token 失败", e);
                throw new IllegalStateException("获取飞书 token 失败: " + e.getMessage(), e);
            }
        }
    }

    /**
     * 发送文本消息到指定用户。
     *
     * @param receiveIdType 接收者 ID 类型: open_id / user_id / email
     * @param receiveId     接收者 ID
     * @param text          文本内容
     * @return 飞书消息 ID
     */
    public String sendTextMessage(String receiveIdType, String receiveId, String text) {
        String content;
        try {
            content = objectMapper.writeValueAsString(Map.of("text", text));
        } catch (Exception e) {
            throw new IllegalStateException("序列化消息内容失败", e);
        }
        return sendMessage(receiveIdType, receiveId, "text", content);
    }

    /**
     * 发送交互卡片消息。
     *
     * @param receiveIdType 接收者 ID 类型
     * @param receiveId     接收者 ID
     * @param cardJson      卡片 JSON(符合飞书 interactive msg_type)
     * @return 飞书消息 ID
     */
    public String sendCardMessage(String receiveIdType, String receiveId, String cardJson) {
        return sendMessage(receiveIdType, receiveId, "interactive", cardJson);
    }

    /**
     * 发送消息通用方法。
     *
     * @param receiveIdType open_id / user_id / email
     * @param receiveId     接收者
     * @param msgType       text / interactive / post 等
     * @param content       消息内容 JSON 字符串
     * @return 飞书消息 ID
     */
    private String sendMessage(String receiveIdType, String receiveId, String msgType, String content) {
        String token = getTenantAccessToken();
        Map<String, Object> body = Map.of(
            "receive_id", receiveId,
            "msg_type", msgType,
            "content", content
        );
        try {
            String resp = feishuRestClient.post()
                .uri(uriBuilder -> uriBuilder
                    .path("/open-apis/im/v1/messages")
                    .queryParam("receive_id_type", receiveIdType)
                    .build())
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class);
            JsonNode node = objectMapper.readTree(resp);
            int code = node.path("code").asInt(-1);
            if (code != 0) {
                throw new IllegalStateException(
                    "发送飞书消息失败: code=" + code + ", msg=" + node.path("msg").asText());
            }
            String messageId = node.path("data").path("message_id").asText();
            log.info("飞书消息已发送: receive_id={}, msg_type={}, message_id={}",
                receiveId, msgType, messageId);
            return messageId;
        } catch (Exception e) {
            log.error("发送飞书消息失败: receive_id={}", receiveId, e);
            throw new IllegalStateException("发送飞书消息失败: " + e.getMessage(), e);
        }
    }

    /**
     * 根据 notify-email 配置发送文本通知(默认通知邮箱对应的飞书账号)。
     *
     * @param text 文本内容
     * @return 飞书消息 ID
     */
    public String sendNotification(String text) {
        String email = feishuConfig.getNotifyEmail();
        if (email == null || email.isBlank()) {
            throw new IllegalStateException("未配置 feishu.notify-email");
        }
        return sendTextMessage("email", email, text);
    }

    /**
     * 向多维表格新增一条记录。
     *
     * <p>用于 submit_requirement 工具把需求卡写入审批表格；
     * 表格需先授权给应用（飞书开放平台 Bitable 读写 scope）。</p>
     *
     * @param appToken 多维表格 app_token
     * @param tableId  表格 table_id
     * @param fields   字段名到值的映射（值支持 String/Number/Boolean）
     * @return 新记录的 record_id
     */
    public String createBitableRecord(String appToken, String tableId, Map<String, Object> fields) {
        String token = getTenantAccessToken();
        Map<String, Object> body = Map.of("fields", fields);
        try {
            String resp = feishuRestClient.post()
                .uri("/open-apis/bitable/v1/apps/{appToken}/tables/{tableId}/records",
                    appToken, tableId)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class);
            JsonNode node = objectMapper.readTree(resp);
            int code = node.path("code").asInt(-1);
            if (code != 0) {
                throw new IllegalStateException(
                    "写入飞书多维表格失败: code=" + code + ", msg=" + node.path("msg").asText());
            }
            String recordId = node.path("data").path("record").path("record_id").asText();
            log.info("飞书多维表格记录已创建: app_token={}, table_id={}, record_id={}",
                appToken, tableId, recordId);
            return recordId;
        } catch (Exception e) {
            log.error("写入飞书多维表格失败: app_token={}, table_id={}", appToken, tableId, e);
            throw new IllegalStateException("写入飞书多维表格失败: " + e.getMessage(), e);
        }
    }

    /**
     * 按记录 id 批量读取多维表格记录的字段值。
     *
     * <p>用于审批状态轮询：按本地镜像持有的 record_id 拉取表格当前
     * 「状态 / 驳回理由」等字段。单次上限 1000 条（飞书 API 限制），
     * 轮询场景远达不到该量级。</p>
     *
     * @param appToken  多维表格 app_token
     * @param tableId   表格 table_id
     * @param recordIds 要读取的记录 id 列表（1~1000 条）
     * @return record_id → 字段名到原始 JsonNode 的映射（文本字段值为 [{type:"text", text:"..."}] 数组结构）
     */
    public Map<String, Map<String, JsonNode>> getBitableRecords(String appToken, String tableId,
                                                                 List<String> recordIds) {
        if (recordIds == null || recordIds.isEmpty()) {
            return Map.of();
        }
        String token = getTenantAccessToken();
        Map<String, Object> body = Map.of("record_ids", recordIds);
        try {
            String resp = feishuRestClient.post()
                .uri("/open-apis/bitable/v1/apps/{appToken}/tables/{tableId}/records/batch_get",
                    appToken, tableId)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class);
            JsonNode node = objectMapper.readTree(resp);
            int code = node.path("code").asInt(-1);
            if (code != 0) {
                throw new IllegalStateException(
                    "读取飞书多维表格失败: code=" + code + ", msg=" + node.path("msg").asText());
            }
            Map<String, Map<String, JsonNode>> result = new java.util.HashMap<>();
            for (JsonNode record : node.path("data").path("records")) {
                String recordId = record.path("record_id").asText();
                Map<String, JsonNode> fields = new java.util.HashMap<>();
                record.path("fields").fields().forEachRemaining(e -> fields.put(e.getKey(), e.getValue()));
                result.put(recordId, fields);
            }
            return result;
        } catch (Exception e) {
            log.error("读取飞书多维表格失败: app_token={}, table_id={}", appToken, tableId, e);
            throw new IllegalStateException("读取飞书多维表格失败: " + e.getMessage(), e);
        }
    }

    /**
     * 通过邮箱批量查询飞书用户 open_id（human_bridge 建群拉人用）。
     *
     * @param emails 邮箱列表
     * @return 邮箱 → open_id 映射；查不到的邮箱不出现在结果里
     */
    public Map<String, String> getOpenIdsByEmails(List<String> emails) {
        if (emails == null || emails.isEmpty()) {
            return Map.of();
        }
        String token = getTenantAccessToken();
        Map<String, Object> body = Map.of("emails", emails);
        try {
            String resp = feishuRestClient.post()
                .uri(uriBuilder -> uriBuilder
                    .path("/open-apis/contact/v3/users/batch_get_id")
                    .queryParam("user_id_type", "open_id")
                    .build())
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class);
            JsonNode node = objectMapper.readTree(resp);
            int code = node.path("code").asInt(-1);
            if (code != 0) {
                throw new IllegalStateException(
                    "查询飞书用户 id 失败: code=" + code + ", msg=" + node.path("msg").asText());
            }
            Map<String, String> result = new java.util.HashMap<>();
            for (JsonNode user : node.path("data").path("user_list")) {
                String email = user.path("email").asText();
                String openId = user.path("user_id").asText(null);
                if (!email.isBlank() && openId != null && !openId.isBlank()) {
                    result.put(email, openId);
                }
            }
            return result;
        } catch (Exception e) {
            log.error("查询飞书用户 id 失败: emails={}", emails, e);
            throw new IllegalStateException("查询飞书用户 id 失败: " + e.getMessage(), e);
        }
    }

    /**
     * 创建群聊（应用身份，机器人自动在群内）。
     *
     * @param name 群名称
     * @return 群 chat_id
     */
    public String createGroup(String name) {
        String token = getTenantAccessToken();
        Map<String, Object> body = Map.of(
            "name", name,
            "chat_mode", "group",
            "chat_type", "private"
        );
        try {
            String resp = feishuRestClient.post()
                .uri("/open-apis/im/v1/chats")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class);
            JsonNode node = objectMapper.readTree(resp);
            int code = node.path("code").asInt(-1);
            if (code != 0) {
                throw new IllegalStateException(
                    "创建飞书群失败: code=" + code + ", msg=" + node.path("msg").asText());
            }
            String chatId = node.path("data").path("chat_id").asText();
            log.info("飞书群已创建: name={}, chat_id={}", name, chatId);
            return chatId;
        } catch (Exception e) {
            log.error("创建飞书群失败: name={}", name, e);
            throw new IllegalStateException("创建飞书群失败: " + e.getMessage(), e);
        }
    }

    /**
     * 向群聊批量添加成员（open_id）。
     *
     * @param chatId  群 chat_id
     * @param openIds 成员 open_id 列表
     */
    public void addGroupMembers(String chatId, List<String> openIds) {
        if (openIds == null || openIds.isEmpty()) {
            return;
        }
        String token = getTenantAccessToken();
        Map<String, Object> body = Map.of("id_list", openIds);
        try {
            String resp = feishuRestClient.post()
                .uri("/open-apis/im/v1/chats/{chatId}/members", chatId)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class);
            JsonNode node = objectMapper.readTree(resp);
            int code = node.path("code").asInt(-1);
            if (code != 0) {
                throw new IllegalStateException(
                    "添加群成员失败: code=" + code + ", msg=" + node.path("msg").asText());
            }
            log.info("飞书群成员已添加: chat_id={}, count={}", chatId, openIds.size());
        } catch (Exception e) {
            log.error("添加群成员失败: chat_id={}", chatId, e);
            throw new IllegalStateException("添加群成员失败: " + e.getMessage(), e);
        }
    }

    /**
     * 发送文本消息到群聊（复用 sendMessage，receive_id_type=chat_id）。
     */
    public String sendGroupTextMessage(String chatId, String text) {
        return sendMessage("chat_id", chatId, "text",
            objectMapper.valueToTree(Map.of("text", text)).toString());
    }

    /**
     * 解散群聊（到期自动解散用）。
     *
     * <p>飞书要求解散者为群主或群管理员——本应用建群时机器人即为群主。
     * 需要开放平台 im:chat 权限；群已被手动解散时飞书返回非 0 错误码，原样抛出由调用方定夺。</p>
     *
     * @param chatId 群 chat_id
     */
    public void dissolveGroup(String chatId) {
        String token = getTenantAccessToken();
        try {
            String resp = feishuRestClient.delete()
                .uri("/open-apis/im/v1/chats/{chatId}", chatId)
                .header("Authorization", "Bearer " + token)
                .retrieve()
                .body(String.class);
            JsonNode node = objectMapper.readTree(resp);
            int code = node.path("code").asInt(-1);
            if (code != 0) {
                throw new IllegalStateException(
                    "解散飞书群失败: code=" + code + ", msg=" + node.path("msg").asText());
            }
            log.info("飞书群已解散: chat_id={}", chatId);
        } catch (Exception e) {
            log.error("解散飞书群失败: chat_id={}", chatId, e);
            throw new IllegalStateException("解散飞书群失败: " + e.getMessage(), e);
        }
    }
}
