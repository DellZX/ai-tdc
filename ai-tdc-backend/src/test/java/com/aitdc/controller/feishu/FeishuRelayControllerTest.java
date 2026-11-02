package com.aitdc.controller.feishu;

import java.util.concurrent.RejectedExecutionException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.aitdc.service.feishu.FeishuChatBridgeService;

import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * FeishuRelayController 单测：验证密钥校验(401)、正常受理(200)、线程池打满(503)分支。
 *
 * <p>用 standaloneSetup 只装配被测 controller，桥接服务用 Mockito mock，
 * 无需 Redis/DB/飞书凭证即可在本地重复执行。</p>
 *
 * @author ai-tdc
 * @date 2026-11-02
 */
class FeishuRelayControllerTest {

    private static final String EVENT_URL = "/ai-tdc/internal/feishu/event";
    private static final String SECRET = "test-relay-secret";

    private FeishuChatBridgeService bridgeService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        bridgeService = mock(FeishuChatBridgeService.class);
        FeishuRelayController controller = new FeishuRelayController(bridgeService);

        // standalone 环境不走 @Value 注入，反射写入共享密钥
        ReflectionTestUtils.setField(controller, "relaySecret", SECRET);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    @DisplayName("不带密钥/密钥错误 返回 401 且不触发对话")
    void shouldReturn401WhenSecretMissingOrWrong() throws Exception {

        // 场景1：完全不带 X-Relay-Secret 头
        mockMvc.perform(post(EVENT_URL).contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value(401));

        // 场景2：密钥与配置不一致
        mockMvc.perform(post(EVENT_URL).header("X-Relay-Secret", "wrong-secret")
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isUnauthorized());

        // 两种场景都不应触碰桥接服务
        verifyNoInteractions(bridgeService);
    }

    @Test
    @DisplayName("relay secret 配置为空 接口禁用一律 401")
    void shouldReturn401WhenSecretNotConfigured() throws Exception {

        FeishuRelayController controller = new FeishuRelayController(bridgeService);
        ReflectionTestUtils.setField(controller, "relaySecret", "");
        MockMvc disabledMvc = MockMvcBuilders.standaloneSetup(controller).build();

        disabledMvc.perform(post(EVENT_URL).header("X-Relay-Secret", SECRET)
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isUnauthorized());

        verifyNoInteractions(bridgeService);
    }

    @Test
    @DisplayName("密钥匹配 返回 200 并把原始事件原样透传给桥接服务")
    void shouldAcceptEventWhenSecretMatches() throws Exception {

        // 模拟 center-data 转发的飞书 schema 2.0 事件
        String rawEvent = "{\"header\":{\"event_id\":\"evt-1\",\"event_type\":\"im.message.receive_v1\"},\"event\":{}}";

        mockMvc.perform(post(EVENT_URL).header("X-Relay-Secret", SECRET)
                .contentType(MediaType.APPLICATION_JSON).content(rawEvent))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(0))
            .andExpect(jsonPath("$.msg").value("accepted"));

        // 透传的内容必须与原始 payload 完全一致
        verify(bridgeService).handleAsync(rawEvent);
    }

    @Test
    @DisplayName("线程池打满抛 RejectedExecutionException 转 503 触发飞书重推")
    void shouldReturn503WhenBridgeBusy() throws Exception {

        doThrow(new RejectedExecutionException("pool full")).when(bridgeService).handleAsync(anyString());

        mockMvc.perform(post(EVENT_URL).header("X-Relay-Secret", SECRET)
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.code").value(503))
            .andExpect(jsonPath("$.msg").value("bridge busy"));
    }
}
