package com.aitdc.controller.feishu;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.service.feishu.FeishuChatBridgeService;

/**
 * 飞书事件转发接收接口（服务间内网入口）。
 *
 * <p>链路：用户给机器人发消息 → 飞书长连接（仅线上 center-data 持有）→
 * center-data 收到 im.message.receive_v1 后原样 HTTP 转发到本接口 →
 * 本服务异步处理对话并回复飞书。</p>
 *
 * <p>安全：走 SecurityConfig 白名单（/ai-tdc/internal/**），鉴权用共享密钥
 * header {@code X-Relay-Secret}（与 center-data feishu.relay-secret 配置一致），
 * 不泄露时接口不可用。密钥不匹配返回 401。</p>
 *
 * <p>ack 语义：接口收到后立即入队返回 200，对话在 {@link FeishuChatBridgeService}
 * 专用线程池异步执行；线程池打满抛 RejectedExecutionException 转 503，
 * center-data 侧不 ack 触发飞书重推（落到另一台机器再试）。</p>
 *
 * @author ai-tdc
 * @date 2026-10-30
 */
@RestController
@Validated
@RequestMapping("/ai-tdc/internal/feishu")
public class FeishuRelayController {

    private static final Logger log = LoggerFactory.getLogger(FeishuRelayController.class);

    /** 共享密钥（配置 feishu.relay.secret），空则接口禁用（所有请求 401） */
    @Value("${feishu.relay.secret:}")
    private String relaySecret;

    private final FeishuChatBridgeService feishuChatBridgeService;

    public FeishuRelayController(FeishuChatBridgeService feishuChatBridgeService) {
        this.feishuChatBridgeService = feishuChatBridgeService;
    }

    /**
     * 接收 center-data 转发的飞书事件（payload 为飞书事件原样 JSON，schema 2.0）。
     */
    @PostMapping("/event")
    public ResponseEntity<Map<String, Object>> receiveEvent(
            @RequestHeader(value = "X-Relay-Secret", required = false) String secret,
            @RequestBody String rawEvent) {
        if (!StringUtils.hasText(relaySecret) || !relaySecret.equals(secret)) {
            log.warn("FeishuRelayController: 非法转发请求被拒绝(密钥不匹配)");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("code", 401, "msg", "invalid relay secret"));
        }
        try {
            feishuChatBridgeService.handleAsync(rawEvent);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            // 线程池打满:不 ack,让 center-data 不返回成功、飞书超时重推
            log.warn("FeishuRelayController: 飞书对话线程池已满,返回 503 等待重推");
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("code", 503, "msg", "bridge busy"));
        }
        return ResponseEntity.ok(Map.of("code", 0, "msg", "accepted"));
    }
}
