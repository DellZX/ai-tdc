package com.aitdc.service.feishu;

import java.time.Instant;
import java.util.ArrayList;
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
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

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
     * 按飞书 open_id 查询通讯录用户信息（飞书通道身份映射用：open_id → email）。
     *
     * <p>需要应用开通 contact:user.base:readonly（邮箱需 contact:user.email:readonly）权限。
     * 返回原始 JSON（code/data.user.email 结构），由调用方解析。</p>
     *
     * @param openId 飞书用户 open_id
     * @return 通讯录接口原始响应
     */
    public String getUserByOpenId(String openId) {
        String token = getTenantAccessToken();
        return feishuRestClient.get()
            .uri(uriBuilder -> uriBuilder.path("/open-apis/contact/v3/users/{open_id}")
                .queryParam("user_id_type", "open_id")
                .build(openId))
            .header("Authorization", "Bearer " + token)
            .retrieve()
            .body(String.class);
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

    /** 流式卡片正文元素 id（创建卡片时固定,更新时按此定位） */
    public static final String STREAM_ELEMENT_ID = "reply_md";

    /**
     * 创建流式卡片实体(CardKit JSON 2.0),开启 streaming_mode,返回 card_id。
     *
     * <p>卡片结构:标题「AI-TDC」+ 一个 markdown 正文元素,初始文案"正在思考中…"。
     * 后续由 {@link #updateCardElement} 持续刷新正文实现打字机效果,结束后
     * {@link #setCardStreaming} 关闭流式模式定型。需要应用开通 cardkit 写权限。</p>
     *
     * @return card_id(卡片实体 id)
     */
    public String createStreamingCard() {
        // 官方 JSON 2.0 结构:streaming_mode 必须放 config 下(放顶层 settings 无效,流式更新会报未开启)
        Map<String, Object> card = Map.of(
            "schema", "2.0",
            "config", Map.of("update_multi", true, "style_version", "2.0.0", "streaming_mode", true),
            "card_link", Map.of(),
            "header", Map.of(
                "title", Map.of("tag", "plain_text", "content", "AI-TDC"),
                "template", "blue"),
            "body", Map.of(
                "elements", List.of(Map.of(
                    "tag", "markdown",
                    "content", "正在思考中…",
                    "element_id", STREAM_ELEMENT_ID))));
        try {
            // CardKit 创建卡片接口的 data 字段要求 JSON 字符串(传对象会报 9499 Invalid parameter type in json: Data)
            Map<String, Object> body = Map.of("type", "card_json", "data", objectMapper.writeValueAsString(card));
            String resp = feishuRestClient.post()
                .uri("/open-apis/cardkit/v1/cards")
                .header("Authorization", "Bearer " + getTenantAccessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class);
            JsonNode node = objectMapper.readTree(resp);
            if (node.path("code").asInt(-1) != 0) {
                throw new IllegalStateException("创建流式卡片失败: code=" + node.path("code").asInt()
                    + ", msg=" + node.path("msg").asText());
            }
            return node.path("data").path("card_id").asText();
        } catch (Exception e) {
            throw new IllegalStateException("创建流式卡片失败: " + e.getMessage(), e);
        }
    }

    /**
     * 发送"卡片实体引用"消息到会话(与整卡 JSON 的 interactive 不同,这里只引用 card_id,
     * 卡片内容由 CardKit 实体持续更新,已发出去的消息实时变化)。
     *
     * @return 飞书消息 ID
     */
    public String sendCardEntityMessage(String receiveIdType, String receiveId, String cardId) {
        String content;
        try {
            content = objectMapper.writeValueAsString(Map.of(
                "type", "card", "data", Map.of("card_id", cardId, "version_tag", "latest")));
        } catch (Exception e) {
            throw new IllegalStateException("序列化卡片引用失败", e);
        }
        return sendMessage(receiveIdType, receiveId, "interactive", content);
    }

    /**
     * 流式刷新卡片正文元素内容(打字机效果的关键接口,可高频调用)。
     *
     * @param cardId    卡片实体 id
     * @param content   累积的 markdown 正文(全量覆盖,飞书端做增量渲染)
     * @param sequence  卡片内单调递增序号(CardKit 必填,防并发乱序,与 settings 更新共用同一序列)
     */
    public void updateCardElement(String cardId, String content, long sequence) {
        try {
            String resp = feishuRestClient.put()
                .uri("/open-apis/cardkit/v1/cards/{card_id}/elements/{element_id}/content",
                    cardId, STREAM_ELEMENT_ID)
                .header("Authorization", "Bearer " + getTenantAccessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("content", content, "sequence", sequence))
                .retrieve()
                .body(String.class);
            JsonNode node = objectMapper.readTree(resp);
            if (node.path("code").asInt(-1) != 0) {
                throw new IllegalStateException("更新卡片内容失败: code=" + node.path("code").asInt()
                    + ", msg=" + node.path("msg").asText());
            }
        } catch (Exception e) {
            throw new IllegalStateException("更新卡片内容失败: " + e.getMessage(), e);
        }
    }

    /**
     * 结束/开启卡片流式模式(streaming_mode=false 后卡片定型,不再显示"生成中"动效)。
     *
     * @param sequence 卡片内单调递增序号(CardKit 必填,与正文更新共用同一序列)
     */
    public void setCardStreaming(String cardId, boolean streaming, long sequence) {
        try {
            // 官方规则:该方法为 PATCH;settings 字段是序列化 JSON 字符串,streaming_mode 在 config 下;sequence 严格递增
            Map<String, Object> body = Map.of(
                "settings", objectMapper.writeValueAsString(Map.of("config", Map.of("streaming_mode", streaming))),
                "sequence", sequence);
            String resp = feishuRestClient.patch()
                .uri("/open-apis/cardkit/v1/cards/{card_id}/settings", cardId)
                .header("Authorization", "Bearer " + getTenantAccessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class);
            JsonNode node = objectMapper.readTree(resp);
            if (node.path("code").asInt(-1) != 0) {
                throw new IllegalStateException("更新卡片设置失败: code=" + node.path("code").asInt()
                    + ", msg=" + node.path("msg").asText());
            }
        } catch (Exception e) {
            throw new IllegalStateException("更新卡片设置失败: " + e.getMessage(), e);
        }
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
     * 上传图片到飞书，返回 image_key（推送卡片里嵌看板截图用）。
     *
     * <p>接口: POST /open-apis/im/v1/images，multipart 表单，image_type=message；
     * 需要 im:resource 权限。图片 ≤10MB,支持 PNG/JPEG。</p>
     *
     * @param imageBytes 图片二进制（PNG）
     * @return image_key
     */
    public String uploadImage(byte[] imageBytes) {
        String token = getTenantAccessToken();
        try {
            org.springframework.core.io.ByteArrayResource image =
                new org.springframework.core.io.ByteArrayResource(imageBytes) {
                    @Override
                    public String getFilename() {
                        // 飞书 multipart 校验要求带文件名,不能为空
                        return "dashboard.png";
                    }
                };
            org.springframework.util.MultiValueMap<String, Object> form = new org.springframework.util.LinkedMultiValueMap<>();
            form.add("image_type", "message");
            form.add("image", image);
            String resp = feishuRestClient.post()
                .uri("/open-apis/im/v1/images")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(form)
                .retrieve()
                .body(String.class);
            JsonNode node = objectMapper.readTree(resp);
            int code = node.path("code").asInt(-1);
            if (code != 0) {
                throw new IllegalStateException(
                    "上传飞书图片失败: code=" + code + ", msg=" + node.path("msg").asText());
            }
            return node.path("data").path("image_key").asText();
        } catch (Exception e) {
            log.error("上传飞书图片失败: size={}", imageBytes.length, e);
            throw new IllegalStateException("上传飞书图片失败: " + e.getMessage(), e);
        }
    }

    /**
     * 拉取机器人所在群列表（推送配置里"选择接收群"下拉数据源）。
     *
     * <p>接口: GET /open-apis/im/v1/chats?page_size=100；机器人不在的群发不了消息，
     * 所以前端下拉只展示该列表。返回 [{chatId, name}]。</p>
     */
    public List<Map<String, Object>> listBotChats() {
        String token = getTenantAccessToken();
        try {
            String resp = feishuRestClient.get()
                .uri(uriBuilder -> uriBuilder
                    .path("/open-apis/im/v1/chats")
                    .queryParam("page_size", 100)
                    .build())
                .header("Authorization", "Bearer " + token)
                .retrieve()
                .body(String.class);
            JsonNode node = objectMapper.readTree(resp);
            int code = node.path("code").asInt(-1);
            if (code != 0) {
                throw new IllegalStateException(
                    "拉取飞书群列表失败: code=" + code + ", msg=" + node.path("msg").asText());
            }
            List<Map<String, Object>> result = new ArrayList<>();
            for (JsonNode chat : node.path("data").path("items")) {
                result.add(Map.of(
                    "chatId", chat.path("chat_id").asText(),
                    "name", chat.path("name").asText()));
            }
            return result;
        } catch (Exception e) {
            log.error("拉取飞书群列表失败", e);
            throw new IllegalStateException("拉取飞书群列表失败: " + e.getMessage(), e);
        }
    }

    /**
     * 按邮箱解析单个用户的飞书 open_id（个人推送目标解析用）。
     *
     * @param email 用户邮箱
     * @return open_id
     * @throws IllegalStateException 邮箱未注册飞书/解析失败
     */
    public String resolveOpenIdByEmail(String email) {
        return getOpenIdsByEmails(List.of(email)).entrySet().stream()
            .findFirst()
            .map(Map.Entry::getValue)
            .orElseThrow(() -> new IllegalStateException("邮箱 " + email + " 未关联到飞书用户"));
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
     * 创建飞书文档（应用身份，指定文件夹）。
     *
     * <p>用于 AI 会话内代建文档；文档归属应用，创建后通常立即调用
     * {@link #grantFilePermission} 把 full_access 授权给当前用户，达到"用户创建"的使用体验。</p>
     *
     * @param title       文档标题
     * @param folderToken 目标文件夹 token（null/空则落应用个人空间）
     * @return document_id（同时是文档 API 操作的 file_token）
     */
    public String createDocument(String title, String folderToken) {
        String token = getTenantAccessToken();
        Map<String, Object> body = folderToken == null || folderToken.isBlank()
            ? Map.of("title", title)
            : Map.of("title", title, "folder_token", folderToken);
        try {
            String resp = feishuRestClient.post()
                .uri("/open-apis/docx/v1/documents")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class);
            JsonNode node = objectMapper.readTree(resp);
            int code = node.path("code").asInt(-1);
            if (code != 0) {
                throw new IllegalStateException(
                    "创建飞书文档失败: code=" + code + ", msg=" + node.path("msg").asText());
            }
            String documentId = node.path("data").path("document").path("document_id").asText();
            log.info("飞书文档已创建: title={}, document_id={}", title, documentId);
            return documentId;
        } catch (Exception e) {
            log.error("创建飞书文档失败: title={}", title, e);
            throw new IllegalStateException("创建飞书文档失败: " + e.getMessage(), e);
        }
    }

    /** AI-TDC 专属文档文件夹 token 缓存（应用生命周期内首次解析后复用，避免每次建文档都遍历目录） */
    private volatile String aiTdcFolderToken;

    /**
     * 获取应用云空间根目录 token（root_folder meta 接口）。
     *
     * <p>该目录下是"媒介部""抖音热点榜截图"等业务文件夹；AI 创建的文档统一归档在
     * 此目录下的 ai-tdc 文件夹（与媒介部平级），禁止混入任何业务文件夹。</p>
     */
    private String getAppRootFolderToken(String token) {
        try {
            String resp = feishuRestClient.get()
                .uri("/open-apis/drive/explorer/v2/root_folder/meta")
                .header("Authorization", "Bearer " + token)
                .retrieve()
                .body(String.class);
            JsonNode node = objectMapper.readTree(resp);
            int code = node.path("code").asInt(-1);
            if (code != 0) {
                throw new IllegalStateException(
                    "获取应用云空间根目录失败: code=" + code + ", msg=" + node.path("msg").asText());
            }
            return node.path("data").path("token").asText();
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            log.error("获取应用云空间根目录失败", e);
            throw new IllegalStateException("获取应用云空间根目录失败: " + e.getMessage(), e);
        }
    }

    /**
     * 解析 AI-TDC 专属文档文件夹：在应用云空间根目录（与"媒介部"平级的层级）下查找名为
     * ai-tdc 的文件夹，不存在则自动创建并缓存。
     *
     * <p>背景（2026-10-27 用户反馈）：AI 创建的文档此前直接落在媒介部根目录下与媒介部
     * 文件混放；用户要求与媒介部平级建立 ai-tdc 专属根目录，媒介部目录只放媒介部文件。</p>
     *
     * @return ai-tdc 文件夹 token；目录操作失败时抛异常
     */
    public String resolveAiTdcFolder() {
        String cached = aiTdcFolderToken;
        if (cached != null && !cached.isBlank()) {
            return cached;
        }

        String token = getTenantAccessToken();
        String root = getAppRootFolderToken(token);
        try {
            // 先在根文件夹下找名为 ai-tdc 的子文件夹
            String resp = feishuRestClient.get()
                .uri(uriBuilder -> uriBuilder.path("/open-apis/drive/v1/files")
                    .queryParam("folder_token", root)
                    .queryParam("page_size", 200)
                    .build())
                .header("Authorization", "Bearer " + token)
                .retrieve()
                .body(String.class);
            JsonNode node = objectMapper.readTree(resp);
            int code = node.path("code").asInt(-1);
            if (code != 0) {
                throw new IllegalStateException(
                    "列出根文件夹失败: code=" + code + ", msg=" + node.path("msg").asText());
            }
            for (JsonNode file : node.path("data").path("files")) {
                if ("folder".equals(file.path("type").asText())
                        && "ai-tdc".equalsIgnoreCase(file.path("name").asText())) {
                    aiTdcFolderToken = file.path("token").asText();
                    log.info("复用已存在的 ai-tdc 专属文件夹: folder_token={}", aiTdcFolderToken);
                    return aiTdcFolderToken;
                }
            }

            // 不存在则自动创建。注意：folder_token 必须放 body（官方文档写 query 参数，
            // 本租户实测 query 传参会报 99992402 folder_token is required，2026-10-27 验证）
            String created = feishuRestClient.post()
                .uri("/open-apis/drive/v1/files/create_folder")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("name", "ai-tdc", "folder_token", root))
                .retrieve()
                .body(String.class);
            JsonNode createdNode = objectMapper.readTree(created);
            int createdCode = createdNode.path("code").asInt(-1);
            if (createdCode != 0) {
                throw new IllegalStateException("创建 ai-tdc 文件夹失败: code=" + createdCode
                    + ", msg=" + createdNode.path("msg").asText());
            }
            aiTdcFolderToken = createdNode.path("data").path("token").asText();
            log.info("已创建 AI-TDC 专属飞书文件夹: folder_token={}", aiTdcFolderToken);
            return aiTdcFolderToken;
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            log.error("解析 ai-tdc 专属文件夹失败", e);
            throw new IllegalStateException("解析 ai-tdc 专属文件夹失败: " + e.getMessage(), e);
        }
    }

    /**
     * 读取飞书文档纯文本正文（raw_content，不含格式）。
     *
     * @param documentId 文档 document_id
     * @return 文档纯文本内容
     */
    public String getDocumentRawContent(String documentId) {
        String token = getTenantAccessToken();
        try {
            String resp = feishuRestClient.get()
                .uri("/open-apis/docx/v1/documents/{documentId}/raw_content", documentId)
                .header("Authorization", "Bearer " + token)
                .retrieve()
                .body(String.class);
            JsonNode node = objectMapper.readTree(resp);
            int code = node.path("code").asInt(-1);
            if (code != 0) {
                throw new IllegalStateException(
                    "读取飞书文档失败: code=" + code + ", msg=" + node.path("msg").asText());
            }
            return node.path("data").path("content").asText();
        } catch (Exception e) {
            log.error("读取飞书文档失败: document_id={}", documentId, e);
            throw new IllegalStateException("读取飞书文档失败: " + e.getMessage(), e);
        }
    }

    /**
     * 向文档末尾追加 Markdown 内容（解析为飞书块：标题/列表/待办/引用/代码/分割线/表格）。
     *
     * <p>无法识别的行按普通段落写入；表格超限时截取写入并在文档内追加提示段落
     * （上限见 {@link FeishuDocMarkdownConverter#MAX_TABLE_ROWS}/{@link FeishuDocMarkdownConverter#MAX_TABLE_COLS}）。</p>
     *
     * @param documentId 文档 document_id
     * @param markdown   Markdown 文本
     */
    public void appendDocumentMarkdown(String documentId, String markdown) {
        List<FeishuDocMarkdownConverter.DocBlock> blocks = FeishuDocMarkdownConverter.parse(markdown);
        if (blocks.isEmpty()) {
            return;
        }
        // 按原文顺序写入：表格触发单独的 descendant 写入，前后文本块分批 flush
        List<ObjectNode> pending = new ArrayList<>();
        for (FeishuDocMarkdownConverter.DocBlock block : blocks) {
            if (block.kind == FeishuDocMarkdownConverter.BlockKind.TABLE) {
                if (!pending.isEmpty()) {
                    appendBlocks(documentId, pending);
                    pending.clear();
                }
                insertTableBlock(documentId, block);
                if (block.isTableTruncated()) {
                    pending.add(buildBlockJson(truncationNoticeBlock(block)));
                }
            } else {
                pending.add(buildBlockJson(block));
            }
        }
        if (!pending.isEmpty()) {
            appendBlocks(documentId, pending);
        }
    }

    /** 表格截取提示段落内容（2026-10-27 用户确认策略：截取写入 + 文档内提示） */
    private FeishuDocMarkdownConverter.DocBlock truncationNoticeBlock(FeishuDocMarkdownConverter.DocBlock table) {
        String notice = "⚠️ 原始表格共 " + table.tableTotalRows + " 行 × " + table.tableTotalCols
            + " 列，超出单表 " + FeishuDocMarkdownConverter.MAX_TABLE_ROWS + " 行 × "
            + FeishuDocMarkdownConverter.MAX_TABLE_COLS + " 列上限，已截取前 " + table.tableRows.size()
            + " 行 × " + table.tableRows.get(0).size()
            + " 列写入；全量数据请使用导出 Excel 功能获取。";
        return FeishuDocMarkdownConverter.DocBlock.text(
            FeishuDocMarkdownConverter.BlockKind.PARAGRAPH,
            List.of(new FeishuDocMarkdownConverter.InlineRun(notice, false, false, false, null)));
    }

    /** 批量追加子块到文档末尾 */
    private void appendBlocks(String documentId, List<ObjectNode> children) {
        ObjectNode body = objectMapper.createObjectNode();
        body.set("children", objectMapper.valueToTree(children));

        String token = getTenantAccessToken();
        try {
            String resp = feishuRestClient.post()
                .uri("/open-apis/docx/v1/documents/{documentId}/blocks/{documentId}/children", documentId, documentId)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(objectMapper.writeValueAsString(body))
                .retrieve()
                .body(String.class);
            JsonNode node = objectMapper.readTree(resp);
            int code = node.path("code").asInt(-1);
            if (code != 0) {
                throw new IllegalStateException(
                    "写入飞书文档失败: code=" + code + ", msg=" + node.path("msg").asText());
            }
            log.info("飞书文档已追加块: document_id={}, blocks={}", documentId, children.size());
        } catch (Exception e) {
            log.error("写入飞书文档失败: document_id={}", documentId, e);
            throw new IllegalStateException("写入飞书文档失败: " + e.getMessage(), e);
        }
    }

    /** DocBlock → 飞书写块 JSON（block_type + 类型属性键，键名以本租户实测为准） */
    private ObjectNode buildBlockJson(FeishuDocMarkdownConverter.DocBlock block) {
        ObjectNode node = objectMapper.createObjectNode();
        switch (block.kind) {
            case HEADING -> {
                node.put("block_type", 2 + block.headingLevel); // heading1~6 = 3~8
                putInlineElements(node.putObject("heading" + block.headingLevel), block.inlines);
            }
            case BULLET -> {
                node.put("block_type", 12);
                putInlineElements(node.putObject("bullet"), block.inlines);
            }
            case ORDERED -> {
                node.put("block_type", 13);
                putInlineElements(node.putObject("ordered"), block.inlines);
            }
            case TODO -> {
                node.put("block_type", 17);
                ObjectNode todo = node.putObject("todo");
                putInlineElements(todo, block.inlines);
                todo.putObject("style").put("done", block.todoDone);
            }
            case QUOTE -> {
                node.put("block_type", 15);
                putInlineElements(node.putObject("quote"), block.inlines);
            }
            case CODE -> {
                node.put("block_type", 14);
                ObjectNode code = node.putObject("code");
                ObjectNode run = code.putArray("elements").addObject().putObject("text_run");
                run.put("content", block.codeText);
            }
            case DIVIDER -> {
                node.put("block_type", 22);
                node.putObject("divider");
            }
            default -> {
                node.put("block_type", 2);
                // 注意：text block 属性键名实测为 "text"（本租户 docx API 版本），
                // 官方文档示例写的 "paragraph" 会导致 1770001 invalid param，
                // 已通过 GET /documents/{id}/blocks 返回结构与写块矩阵实验双重确认
                putInlineElements(node.putObject("text"), block.inlines);
            }
        }
        return node;
    }

    /** 行内片段 → elements 数组（text_run + text_element_style，无样式时省略 style 节点） */
    private void putInlineElements(ObjectNode container, List<FeishuDocMarkdownConverter.InlineRun> inlines) {
        ArrayNode elements = container.putArray("elements");
        if (inlines == null || inlines.isEmpty()) {
            elements.addObject().putObject("text_run").put("content", "");
            return;
        }
        for (FeishuDocMarkdownConverter.InlineRun run : inlines) {
            ObjectNode textRun = elements.addObject().putObject("text_run");
            textRun.put("content", run.text());
            ObjectNode style = textRun.putObject("text_element_style");
            if (run.bold()) {
                style.put("bold", true);
            }
            if (run.italic()) {
                style.put("italic", true);
            }
            if (run.inlineCode()) {
                style.put("inline_code", true);
            }
            if (run.link() != null && !run.link().isBlank()) {
                style.putObject("link").put("url", run.link());
            }
            if (style.isEmpty()) {
                textRun.remove("text_element_style");
            }
        }
    }

    /**
     * 向文档末尾插入表格块（descendant 一次性写入整棵子树：table → cells → text）。
     *
     * <p>table 块（block_type=31）创建时通过 cells/children_id 声明 cell 结构，
     * cell 块（block_type=32）下挂一个 text 块承载单元格文本。</p>
     */
    private void insertTableBlock(String documentId, FeishuDocMarkdownConverter.DocBlock tableBlock) {
        int rows = tableBlock.tableRows.size();
        int cols = tableBlock.tableRows.get(0).size();

        String tableId = "tbl" + System.nanoTime();
        ObjectNode table = objectMapper.createObjectNode();
        table.put("block_id", tableId);
        table.put("block_type", 31);
        // 官方 FAQ 写块结构（2026-10-27 实测对齐）：table 属性只放 property，
        // cell id 列表用块级 "children" 声明；每个 descendant 元素（含叶子）都要有 children
        table.putObject("table").putObject("property")
            .put("row_size", rows).put("column_size", cols);
        ArrayNode childrenIds = table.putArray("children");

        ArrayNode descendants = objectMapper.createArrayNode();
        descendants.add(table);
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                String cellId = tableId + "_c" + r + "_" + c;
                String textId = cellId + "_t";
                childrenIds.add(cellId);

                ObjectNode cell = descendants.addObject();
                cell.put("block_id", cellId);
                cell.put("block_type", 32);
                cell.putObject("table_cell");
                cell.putArray("children").add(textId);

                ObjectNode text = descendants.addObject();
                text.put("block_id", textId);
                text.put("block_type", 2);
                ObjectNode textRun = text.putObject("text").putArray("elements").addObject().putObject("text_run");
                textRun.put("content", tableBlock.tableRows.get(r).get(c));
                text.putArray("children");
            }
        }

        ObjectNode body = objectMapper.createObjectNode();
        // 顶层 children_id：声明直接挂在目标块下的根节点（这里即 table 块本身）
        body.set("children_id", objectMapper.valueToTree(List.of(tableId)));
        body.set("descendants", descendants);

        String token = getTenantAccessToken();
        try {
            String resp = feishuRestClient.post()
                .uri("/open-apis/docx/v1/documents/{documentId}/blocks/{documentId}/descendant", documentId, documentId)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(objectMapper.writeValueAsString(body))
                .retrieve()
                .body(String.class);
            JsonNode node = objectMapper.readTree(resp);
            int code = node.path("code").asInt(-1);
            if (code != 0) {
                throw new IllegalStateException(
                    "写入飞书表格块失败: code=" + code + ", msg=" + node.path("msg").asText());
            }
            log.info("飞书表格块已插入: document_id={}, rows={}, cols={}", documentId, rows, cols);
        } catch (Exception e) {
            log.error("写入飞书表格块失败: document_id={}", documentId, e);
            throw new IllegalStateException("写入飞书表格块失败: " + e.getMessage(), e);
        }
    }

    /**
     * 给飞书云文档/表格授权指定成员（权限管理）。
     *
     * @param fileToken  文档/表格 token
     * @param fileType   文件类型: docx / sheet / bitable 等
     * @param memberType 成员类型: openid / email / opendepartmentid 等
     * @param memberId   成员 id（与 memberType 对应）
     * @param perm       权限: full_access / edit / view
     */
    public void grantFilePermission(String fileToken, String fileType,
                                    String memberType, String memberId, String perm) {
        String token = getTenantAccessToken();
        Map<String, String> body = Map.of(
            "member_type", memberType,
            "member_id", memberId,
            "perm", perm
        );
        try {
            String resp = feishuRestClient.post()
                .uri(uriBuilder -> uriBuilder
                    .path("/open-apis/drive/v1/permissions/{fileToken}/members")
                    .queryParam("type", fileType)
                    .queryParam("need_notification", true)
                    .build(fileToken))
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class);
            JsonNode node = objectMapper.readTree(resp);
            int code = node.path("code").asInt(-1);
            if (code != 0) {
                throw new IllegalStateException(
                    "飞书文档授权失败: code=" + code + ", msg=" + node.path("msg").asText());
            }
            log.info("飞书文档已授权: file_token={}, member={}, perm={}", fileToken, memberId, perm);
        } catch (Exception e) {
            log.error("飞书文档授权失败: file_token={}, member={}", fileToken, memberId, e);
            throw new IllegalStateException("飞书文档授权失败: " + e.getMessage(), e);
        }
    }

    /**
     * 分页读取多维表格记录（字段值已可读化）。
     *
     * <p>富文本类字段值飞书返回 [{type:"text",text:"..."}] 数组结构，
     * 本方法统一拼接为纯文本字符串，AI 工具层无需再处理嵌套结构。
     * 单次上限 500 条（飞书 API 限制），本方法单页读取、不做深翻页。</p>
     *
     * @param appToken 多维表格 app_token
     * @param tableId  表格 table_id
     * @param pageSize 单页条数（1~500）
     * @return 记录列表，每条含 record_id 与可读化后的 fields
     */
    public List<ObjectNode> listBitableRecords(String appToken, String tableId, int pageSize) {
        String token = getTenantAccessToken();
        try {
            String resp = feishuRestClient.get()
                .uri(uriBuilder -> uriBuilder
                    .path("/open-apis/bitable/v1/apps/{appToken}/tables/{tableId}/records")
                    .queryParam("page_size", Math.min(Math.max(pageSize, 1), 500))
                    .build(appToken, tableId))
                .header("Authorization", "Bearer " + token)
                .retrieve()
                .body(String.class);
            JsonNode node = objectMapper.readTree(resp);
            int code = node.path("code").asInt(-1);
            if (code != 0) {
                throw new IllegalStateException(
                    "读取飞书多维表格失败: code=" + code + ", msg=" + node.path("msg").asText());
            }
            List<ObjectNode> result = new ArrayList<>();
            for (JsonNode record : node.path("data").path("items")) {
                ObjectNode item = objectMapper.createObjectNode();
                item.put("record_id", record.path("record_id").asText());
                item.set("fields", simplifyBitableFields(record.path("fields")));
                result.add(item);
            }
            return result;
        } catch (Exception e) {
            log.error("读取飞书多维表格失败: app_token={}, table_id={}", appToken, tableId, e);
            throw new IllegalStateException("读取飞书多维表格失败: " + e.getMessage(), e);
        }
    }

    /** 多维表格字段值可读化：富文本段数组拼接为纯文本，其余结构原样保留 */
    private JsonNode simplifyBitableFields(JsonNode fields) {
        ObjectNode out = objectMapper.createObjectNode();
        fields.fields().forEachRemaining(e -> {
            JsonNode value = e.getValue();
            // 富文本字段值形如 [{type:"text",text:"xxx"}]，拼接各段 text
            if (value.isArray() && value.size() > 0 && value.get(0).has("type")) {
                StringBuilder text = new StringBuilder();
                for (JsonNode segment : value) {
                    text.append(segment.path("text").asText(""));
                }
                out.put(e.getKey(), text.toString());
            } else {
                out.set(e.getKey(), value);
            }
        });
        return out;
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
