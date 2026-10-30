package com.aitdc.service.feishu;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.client.RestClient;

import com.aitdc.Application;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 飞书机器人连通性验证(真实飞书 API,只读接口不产生消息)。
 *
 * <p>验证:tenant_access_token 可获取、机器人应用已启用(activate_status=2)。
 * 消息收发链路由 {@link FeishuChatBridgeE2ETest} 覆盖。</p>
 *
 * @author ai-tdc
 * @date 2026-10-30
 */
@SpringBootTest(classes = Application.class)
class FeishuBotConnectivityE2ETest {

    @Autowired
    private FeishuService feishuService;

    @Autowired
    @Qualifier("feishuRestClient")
    private RestClient feishuRestClient;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void shouldGetTenantAccessToken() {
        String token = feishuService.getTenantAccessToken();
        assertThat(token).as("tenant_access_token 应非空").isNotBlank();
        System.out.println("[连通性测试] tenant_access_token 获取成功(已脱敏): "
            + token.substring(0, Math.min(6, token.length())) + "***");
    }

    @Test
    void shouldBeActiveBot() throws Exception {
        String resp = feishuRestClient.get()
            .uri("/open-apis/bot/v3/info")
            .header("Authorization", "Bearer " + feishuService.getTenantAccessToken())
            .retrieve()
            .body(String.class);
        JsonNode node = objectMapper.readTree(resp);
        assertThat(node.path("code").asInt(-1))
            .as("bot info 查询应成功: %s", resp).isZero();
        assertThat(node.path("bot").path("activate_status").asInt(-1))
            .as("机器人应处于启用状态").isEqualTo(2);
        System.out.println("[连通性测试] 机器人已启用: app_name=" + node.path("bot").path("app_name").asText());
    }
}
