package com.aitdc.controller.dashboard;

import java.util.Map;

import com.aitdc.dto.WidgetDataRequest;
import com.aitdc.service.dashboard.DashboardService;
import com.aitdc.service.dashboard.DashboardWidgetDataService;
import com.aitdc.service.dashboard.push.DashboardPushService;
import com.aitdc.service.dashboard.push.SnapshotUrlService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 看板快照取数接口（免登录，HMAC 签名校验）。
 *
 * <p>仅供定时推送链路的 headless Chrome 渲染快照页调用：页面数据 + 卡片取数
 * 两个接口都带 exp/sig 参数，由 {@link SnapshotUrlService} 统一验证。数据执行
 * 身份固定为看板 owner（推送内容 = owner 搭建的看板,权限口径与 owner 会话一致）。</p>
 *
 * @author ai-tdc
 * @date 2026-11-13
 */
@Validated
@RestController
@RequestMapping("/ai-tdc/dashboard/snapshot")
public class DashboardSnapshotController {

    private final SnapshotUrlService snapshotUrlService;
    private final DashboardService dashboardService;
    private final DashboardWidgetDataService widgetDataService;
    private final DashboardPushService pushService;

    public DashboardSnapshotController(SnapshotUrlService snapshotUrlService,
                                       DashboardService dashboardService,
                                       DashboardWidgetDataService widgetDataService,
                                       DashboardPushService pushService) {
        this.snapshotUrlService = snapshotUrlService;
        this.dashboardService = dashboardService;
        this.widgetDataService = widgetDataService;
        this.pushService = pushService;
    }

    /** 快照页数据（与登录态详情接口同构,前端快照页复用同一套渲染组件） */
    @GetMapping("/{id}")
    public Map<String, Object> snapshot(
            @Positive @PathVariable Long id,
            @RequestParam(name = "exp") String exp,
            @RequestParam(name = "sig") String sig) {
        snapshotUrlService.verify(id, exp, sig);
        Long ownerId = pushService.queryDashboardOwnerId(id);
        return dashboardService.getDashboard(ownerId, id);
    }

    /** 快照页卡片取数（与登录态取数接口同构,签名通过即按 owner 身份执行） */
    @PostMapping("/widget/{wid}/data")
    public Map<String, Object> widgetData(
            @Positive @PathVariable Long wid,
            @RequestParam(name = "dashboard_id") Long dashboardId,
            @RequestParam(name = "exp") String exp,
            @RequestParam(name = "sig") String sig,
            @Valid @RequestBody WidgetDataRequest request) {
        snapshotUrlService.verify(dashboardId, exp, sig);
        Long ownerId = pushService.queryDashboardOwnerId(dashboardId);
        return widgetDataService.fetchWidgetData(ownerId, wid, request);
    }
}
