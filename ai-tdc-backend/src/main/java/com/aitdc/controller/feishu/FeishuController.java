package com.aitdc.controller.feishu;

import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.service.feishu.FeishuService;

/**
 * 飞书通知接口。
 *
 * <p>提供 Skill 执行结果推送到飞书的能力。当前仅支持文本消息,
 * 后续可扩展为卡片消息、模板消息等。</p>
 *
 * @author ai-tdc
 * @date 2026-07-14
 */
@RestController
@RequestMapping("/ai-tdc/feishu")
public class FeishuController {

    private final FeishuService feishuService;

    public FeishuController(FeishuService feishuService) {
        this.feishuService = feishuService;
    }

    /**
     * 发送文本通知到默认通知邮箱(feishu.notify-email)。
     *
     * <p>请求体:</p>
     * <pre>{"text": "要发送的文本内容"}</pre>
     *
     * @param request 包含 text 字段的请求体
     * @return 包含 message_id 的响应
     */
    @PostMapping("/notify")
    public ResponseEntity<Map<String, Object>> notify(@RequestBody NotifyRequest request) {
        if (request.text() == null || request.text().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of(
                "code", 400,
                "message", "text 不能为空"
            ));
        }
        try {
            String messageId = feishuService.sendNotification(request.text());
            return ResponseEntity.ok(Map.of(
                "code", 0,
                "message", "推送成功",
                "message_id", messageId
            ));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of(
                "code", 500,
                "message", "推送失败: " + e.getMessage()
            ));
        }
    }

    /**
     * 发送文本消息到指定接收者。
     *
     * <p>请求体:</p>
     * <pre>
     * {
     *   "receive_id_type": "open_id",
     *   "receive_id": "ou_xxxx",
     *   "text": "消息内容"
     * }
     * </pre>
     *
     * @param request 消息请求
     * @return 包含 message_id 的响应
     */
    @PostMapping("/send")
    public ResponseEntity<Map<String, Object>> send(@RequestBody SendMessageRequest request) {
        if (request.receiveIdType() == null || request.receiveId() == null
            || request.text() == null || request.text().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of(
                "code", 400,
                "message", "receive_id_type / receive_id / text 不能为空"
            ));
        }
        try {
            String messageId = feishuService.sendTextMessage(
                request.receiveIdType(), request.receiveId(), request.text());
            return ResponseEntity.ok(Map.of(
                "code", 0,
                "message", "发送成功",
                "message_id", messageId
            ));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of(
                "code", 500,
                "message", "发送失败: " + e.getMessage()
            ));
        }
    }

    /**
     * 默认通知请求(发送到 feishu.notify-email)。
     *
     * @param text 文本内容
     */
    public record NotifyRequest(String text) {}

    /**
     * 发送消息请求。
     *
     * @param receiveIdType 接收者 ID 类型: open_id / user_id / email
     * @param receiveId     接收者 ID
     * @param text          文本内容
     */
    public record SendMessageRequest(String receiveIdType, String receiveId, String text) {}
}
