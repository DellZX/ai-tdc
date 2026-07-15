package com.aitdc.service.feishu;

import java.time.Instant;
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
}
