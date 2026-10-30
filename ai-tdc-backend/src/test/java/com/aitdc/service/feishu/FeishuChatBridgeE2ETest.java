package com.aitdc.service.feishu;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.StreamUtils;
import org.springframework.web.client.RestClient;

import com.aitdc.Application;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 飞书消息通道端到端验证（真实 Redis/飞书/模型，本地模拟 center-data 转发）。
 *
 * <p>线上链路是"飞书 → center-data 长连接 → HTTP 转发本服务"；本地没有长连接，
 * 本测试直接向转发接口 POST 模拟事件 payload（与 center-data 转发的报文结构一致），
 * 验证：密钥拦截、身份映射（open_id→email→自造 token）、对话链路触发。</p>
 *
 * <p>说明：对话回复是异步发到 fanzongxuan 的飞书私聊，测试只强断言"接口受理 + 身份映射落 Redis"，
 * 最终回复消息请在飞书端人工确认。</p>
 *
 * @author ai-tdc
 * @date 2026-10-30
 */
@SpringBootTest(classes = Application.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class FeishuChatBridgeE2ETest {

    /** 与 application.yml feishu.relay.secret 一致 */
    private static final String RELAY_SECRET = "aitdc-feishu-relay-2026-x7K9mQ2v";

    /** 收件人企业邮箱（测试事件的 sender 就是此人，回复也发给他） */
    private static final String NOTIFY_EMAIL = "fanzongxuan@taihe.com";

    /** 随机端口注入(Boot 4 无 TestRestTemplate,用 RestClient 指向本地端口) */
    @LocalServerPort
    private int port;

    @Autowired
    private FeishuService feishuService;

    @Autowired
    private StringRedisTemplate redisTemplate;

    private RestClient restClient;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUpClient() {
        // JDK HttpClient 收到无 WWW-Authenticate 头的 401 会抛协议异常,
        // 换 SimpleClientHttpRequestFactory(HttpURLConnection)直接透传原始 401
        restClient = RestClient.builder()
            .baseUrl("http://localhost:" + port)
            .requestFactory(new SimpleClientHttpRequestFactory())
            .build();
    }

    /**
     * 用例 1：密钥校验 —— 错误密钥必须 401，防止内网接口裸奔。
     */
    @Test
    @Order(1)
    void shouldRejectWrongSecret() {
        ResponseEntity<String> resp = postEvent(buildEventPayload("ou_wrong_secret_case"), "wrong-secret");
        assertThat(resp.getStatusCode().value()).isEqualTo(401);
        System.out.println("[桥接测试] 错误密钥被正确拒绝: " + resp.getBody());
    }

    /**
     * 用例 2：正确密钥受理事件 → 触发身份映射 → 自造 token 与身份缓存落 Redis。
     *
     * <p>sender open_id 通过通讯录 API 由邮箱换取（与线上真实用户一致），
     * 对话在后台异步执行，回复消息发到该用户飞书私聊（人工查收）。</p>
     */
    @Test
    @Order(2)
    void shouldRelayEventAndMapIdentity() {
        Map<String, String> openIdMap = feishuService.getOpenIdsByEmails(List.of(NOTIFY_EMAIL));
        String openId = openIdMap.get(NOTIFY_EMAIL);
        assertThat(openId).as("通讯录应能按邮箱换取 open_id").isNotBlank();
        System.out.println("[桥接测试] sender open_id=" + openId);

        ResponseEntity<String> resp = postEvent(buildEventPayload(openId), RELAY_SECRET);
        assertThat(resp.getStatusCode().value()).as("转发接口应受理事件").isEqualTo(200);
        System.out.println("[桥接测试] 事件已受理: " + resp.getBody());

        // 简单轮询等待异步身份映射完成（通讯录查询 + 查库 + 造 token,通常数秒内）
        String identityKey = "ai_tdc:feishu:identity:" + openId;
        String identityJson = pollRedisValue(identityKey, 90);
        assertThat(identityJson).as("身份映射应写入 Redis: " + identityKey).isNotBlank();
        System.out.println("[桥接测试] 身份映射已落 Redis(含token,已脱敏): " + maskToken(identityJson));

        // 自造 token 应真实写入 center-data token 空间,且能反查到 user_id
        String token = extractToken(identityJson);
        String userId = redisTemplate.opsForValue().get("center_data:token:" + token);
        assertThat(userId).as("自造 token 应写入 center_data:token: 空间").isNotBlank();
        System.out.println("[桥接测试] 自造 token 有效, user_id=" + userId
            + " (对话回复将异步发到 " + NOTIFY_EMAIL + " 的飞书,请人工查收)");
    }

    /**
     * 构造与 center-data 转发报文结构一致的模拟 im.message.receive_v1 事件。
     */
    private String buildEventPayload(String senderOpenId) {
        // event_id 唯一化,避免重复跑测试时被幂等去重拦截
        String eventId = "e2e-" + UUID.randomUUID();
        try {
            Map<String, Object> payload = Map.of(
                "schema", "2.0",
                "header", Map.of(
                    "event_id", eventId,
                    "event_type", "im.message.receive_v1",
                    "create_time", String.valueOf(System.currentTimeMillis())),
                "event", Map.of(
                    "sender", Map.of(
                        "sender_id", Map.of("open_id", senderOpenId),
                        "sender_type", "user"),
                    "message", Map.of(
                        "message_id", "om_e2e_" + UUID.randomUUID(),
                        "chat_id", "oc_e2e_" + UUID.randomUUID(),
                        "chat_type", "p2p",
                        "message_type", "text",
                        "content", objectMapper.writeValueAsString(
                            Map.of("text", "你好,请用一句话介绍你自己")))));
            return objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            throw new IllegalStateException("构造模拟事件失败", e);
        }
    }

    /**
     * POST 模拟事件到转发接口。用 exchange 读取原始状态码与响应体
     * (retrieve 遇 401 会抛异常,无法直接断言错误响应)。
     */
    private ResponseEntity<String> postEvent(String payload, String secret) {
        return restClient.post()
            .uri("/ai-tdc/internal/feishu/event")
            .header("X-Relay-Secret", secret)
            .header("Content-Type", "application/json")
            .body(payload)
            .exchange((request, response) -> {
                String body = StreamUtils.copyToString(response.getBody(), StandardCharsets.UTF_8);
                return ResponseEntity.status(response.getStatusCode()).body(body);
            });
    }

    /**
     * 每 3 秒轮询一次 Redis，最多等 timeoutSeconds 秒；超时返回 null。
     */
    private String pollRedisValue(String key, int timeoutSeconds) {
        long deadline = System.currentTimeMillis() + timeoutSeconds * 1000L;
        String value = null;
        while (System.currentTimeMillis() < deadline) {
            value = redisTemplate.opsForValue().get(key);
            if (value != null) {
                return value;
            }
            try {
                Thread.sleep(3000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        return value;
    }

    private String extractToken(String identityJson) {
        try {
            return objectMapper.readTree(identityJson).path("token").asText();
        } catch (Exception e) {
            throw new IllegalStateException("解析身份缓存失败: " + identityJson, e);
        }
    }

    /** 日志脱敏：token 只留前 6 位 */
    private String maskToken(String identityJson) {
        return identityJson.replaceAll("(\"token\":\".{6})[^\"]*", "$1***");
    }
}
