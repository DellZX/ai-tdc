package com.aitdc.controller.dashboard;

import java.util.List;
import java.util.Map;

import com.aitdc.dto.DashboardPushConfigRequest;
import com.aitdc.service.dashboard.push.DashboardPushExecutor;
import com.aitdc.service.dashboard.push.DashboardPushService;
import com.aitdc.service.dashboard.push.SnapshotUrlService;
import com.aitdc.service.feishu.FeishuService;
import com.aitdc.service.permission.CurrentUserService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 看板定时推送管理接口（登录态）。
 *
 * @author ai-tdc
 * @date 2026-11-13
 */
@Validated
@RestController
@RequestMapping("/ai-tdc/dashboard/push")
public class DashboardPushController {

    private final DashboardPushService pushService;
    private final DashboardPushExecutor pushExecutor;
    private final SnapshotUrlService snapshotUrlService;
    private final FeishuService feishuService;
    private final CurrentUserService currentUserService;

    public DashboardPushController(DashboardPushService pushService,
                                   DashboardPushExecutor pushExecutor,
                                   SnapshotUrlService snapshotUrlService,
                                   FeishuService feishuService,
                                   CurrentUserService currentUserService) {
        this.pushService = pushService;
        this.pushExecutor = pushExecutor;
        this.snapshotUrlService = snapshotUrlService;
        this.feishuService = feishuService;
        this.currentUserService = currentUserService;
    }

    /** 当前登录用户 id（center-data 用户体系为 Integer,推送域统一按 Long 处理） */
    private Long currentUserId() {
        return Long.valueOf(currentUserService.getCurrentUserId());
    }

    /** 某看板的推送任务清单（仅看板 owner） */
    @GetMapping("/config/list")
    public List<Map<String, Object>> configList(
            @Positive @RequestParam(name = "dashboard_id") Long dashboardId) {
        Long userId = currentUserId();
        return pushService.listConfigs(userId, dashboardId);
    }

    /** 新建/更新推送任务 */
    @PostMapping("/config")
    public Map<String, Object> saveConfig(@Valid @RequestBody DashboardPushConfigRequest request) {
        Long userId = currentUserId();
        Long id = pushService.saveConfig(userId, request);
        return Map.of("id", id);
    }

    /** 删除推送任务（连带历史日志） */
    @DeleteMapping("/config/{id}")
    public Map<String, Object> deleteConfig(@Positive @PathVariable Long id) {
        Long userId = currentUserId();
        pushService.deleteConfig(userId, id);
        return Map.of("deleted", true);
    }

    /** 某任务的推送历史（最近 20 条） */
    @GetMapping("/config/{id}/logs")
    public List<Map<String, Object>> configLogs(@Positive @PathVariable Long id) {
        Long userId = currentUserId();
        return pushService.listLogs(userId, id);
    }

    /** 立即发送一次测试推送（异步执行,结果看推送历史） */
    @PostMapping("/config/{id}/test")
    public Map<String, Object> testPush(@Positive @PathVariable Long id) {
        Long userId = currentUserId();
        // 校验任务归属后再触发,避免越权拿别人任务发消息
        pushService.requireConfigOwner(userId, id);
        pushExecutor.submitPush(id);
        return Map.of("triggered", true, "note", "已触发测试推送,结果请在推送历史中查看");
    }

    /** 获取看板快照页免登录 URL（前端"预览截图效果"用） */
    @GetMapping("/snapshot-url")
    public Map<String, Object> snapshotUrl(
            @Positive @RequestParam(name = "dashboard_id") Long dashboardId) {
        Long userId = currentUserId();
        pushService.requireDashboardOwner(userId, dashboardId);
        return Map.of("url", snapshotUrlService.buildSnapshotUrl(dashboardId));
    }

    /** 机器人所在群列表（"选择接收群"下拉数据源） */
    @GetMapping("/bot/chats")
    public List<Map<String, Object>> botChats() {
        return feishuService.listBotChats();
    }

    /** 按邮箱解析飞书 open_id（"选择接收人"落地值） */
    @PostMapping("/resolve-user")
    public Map<String, Object> resolveUser(@RequestBody Map<String, String> body) {
        String email = body.get("email");
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("email 不能为空");
        }
        return Map.of("openId", feishuService.resolveOpenIdByEmail(email));
    }
}
