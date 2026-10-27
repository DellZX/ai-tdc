package com.aitdc.controller.dashboard;

import java.util.List;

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

import com.aitdc.dto.DashboardSaveRequest;
import com.aitdc.dto.DashboardWidgetPreviewRequest;
import com.aitdc.dto.DashboardWidgetSaveRequest;
import com.aitdc.dto.WidgetDataRequest;
import com.aitdc.dto.WidgetPositionRequest;
import com.aitdc.service.dashboard.DashboardService;
import com.aitdc.service.dashboard.DashboardWidgetDataService;
import com.aitdc.service.permission.CurrentUserService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 自定义看板控制器：看板/卡片 CRUD 入口。
 *
 * <p>路径前缀 /ai-tdc/dashboard，ai-tdc SecurityConfig 对 /ai-tdc/** 登录即放行，
 * 无需注册 backend_api/operation；数据权限（表授权/接口权限）在卡片执行链路内
 * 实时校验，本层只做登录态与 owner 归属校验。</p>
 *
 * <p>卡片数据定义（dataDefinition）只接受 AI 提案链路产出的内容，用户不可手改；
 * 保存时由 {@link DashboardService#validateWidget} 执行全套安全校验。</p>
 *
 * @author ai-tdc
 * @date 2026-10-26
 */
@Validated
@RestController
@RequestMapping("/ai-tdc/dashboard")
public class DashboardController {

    private final DashboardService dashboardService;
    private final DashboardWidgetDataService widgetDataService;
    private final CurrentUserService currentUserService;

    public DashboardController(DashboardService dashboardService,
            DashboardWidgetDataService widgetDataService, CurrentUserService currentUserService) {
        this.dashboardService = dashboardService;
        this.widgetDataService = widgetDataService;
        this.currentUserService = currentUserService;
    }

    /** 看板列表：scope=mine 我的看板 / scope=shared 分享给我的 */
    @GetMapping("/list")
    public Object list(@RequestParam(name = "scope", defaultValue = "mine") String scope) {
        Long userId = requireUserId();
        return "shared".equals(scope)
                ? dashboardService.listSharedWithMe(userId)
                : dashboardService.listMine(userId);
    }

    /** 创建看板（全公司人人可搭） */
    @PostMapping
    public Object create(@Valid @RequestBody DashboardSaveRequest request) {
        return dashboardService.createDashboard(requireUserId(), request);
    }

    /** 更新看板基础信息与布局（仅 owner） */
    @PutMapping("/{id}")
    public Object update(@PathVariable("id") Long id, @Valid @RequestBody DashboardSaveRequest request) {
        dashboardService.updateDashboard(requireUserId(), id, request);
        return java.util.Map.of("ok", true);
    }

    /** 删除看板（仅 owner，逻辑删除） */
    @DeleteMapping("/{id}")
    public Object delete(@PathVariable("id") Long id) {
        dashboardService.deleteDashboard(requireUserId(), id);
        return java.util.Map.of("ok", true);
    }

    /** 看板详情：基础信息 + 卡片清单 + is_owner 标记（owner 或被分享者可看） */
    @GetMapping("/{id}")
    public Object detail(@PathVariable("id") Long id) {
        return dashboardService.getDashboard(requireUserId(), id);
    }

    /** 添加卡片（仅 owner；保存前执行安全校验，AI 提案确认后调用） */
    @PostMapping("/{id}/widget")
    public Object addWidget(@PathVariable("id") Long id,
            @Valid @RequestBody DashboardWidgetSaveRequest request) {
        return dashboardService.addWidget(requireUserId(), id, request);
    }

    /** 更新卡片（仅 owner；数据定义变更重新过保存校验） */
    @PutMapping("/widget/{wid}")
    public Object updateWidget(@PathVariable("wid") Long wid,
            @Valid @RequestBody DashboardWidgetSaveRequest request) {
        return dashboardService.updateWidget(requireUserId(), wid, request);
    }

    /** 更新卡片网格位置（前端拖拽回存，仅 owner） */
    @PutMapping("/widget/{wid}/position")
    public Object updateWidgetPosition(@PathVariable("wid") Long wid,
            @Valid @RequestBody WidgetPositionRequest request) {
        dashboardService.updateWidgetPosition(requireUserId(), wid, request.positionJson());
        return java.util.Map.of("ok", true);
    }

    /** 删除卡片（仅 owner） */
    @DeleteMapping("/widget/{wid}")
    public Object deleteWidget(@PathVariable("wid") Long wid) {
        dashboardService.deleteWidget(requireUserId(), wid);
        return java.util.Map.of("ok", true);
    }

    /**
     * 卡片取数（owner 或被分享者）：
     * SQL 型按创建者身份守卫执行（表可见性实时校验）；API 型按当前查看者身份转发。
     * 入参为过滤器值 + 表格分页 + 用户点列头排序。
     */
    @PostMapping("/widget/{wid}/data")
    public Object widgetData(@PathVariable("wid") Long wid,
            @Valid @RequestBody WidgetDataRequest request) {
        return widgetDataService.fetchWidgetData(requireUserId(), wid, request);
    }

    /** 添加分享对象（仅 owner；指定用户或部门，幂等；分享即审计留痕） */
    @PostMapping("/{id}/share")
    public Object addShare(@PathVariable("id") Long id,
            @NotBlank(message = "targetType不能为空")
            @jakarta.validation.constraints.Pattern(regexp = "user|group", message = "targetType只允许user或group")
            @RequestParam(name = "target_type") String targetType,
            @jakarta.validation.constraints.Positive(message = "targetId必须为正数")
            @RequestParam(name = "target_id") Long targetId) {
        dashboardService.addShare(requireUserId(), id, targetType, targetId);
        return java.util.Map.of("ok", true);
    }

    /** 移除分享（仅 owner） */
    @DeleteMapping("/{id}/share/{shareId}")
    public Object removeShare(@PathVariable("id") Long id, @PathVariable("shareId") Long shareId) {
        dashboardService.removeShare(requireUserId(), id, shareId);
        return java.util.Map.of("ok", true);
    }

    /** 分享清单（仅 owner；含审计字段：谁在何时分享给了谁） */
    @GetMapping("/{id}/shares")
    public Object shares(@PathVariable("id") Long id) {
        return dashboardService.listShares(requireUserId(), id);
    }

    /**
     * 卡片提案预览取数：AI 提案确认前真实执行一次（卡片未保存无 widgetId），
     * 校验同保存校验，执行按当前提案人身份；入参 = 卡片定义 + 过滤器值。
     */
    @PostMapping("/widget/preview")
    public Object previewWidget(@Valid @RequestBody DashboardWidgetPreviewRequest request) {
        return widgetDataService.previewWidgetData(requireUserId(), request.widget(), request.data());
    }

    /**
     * 按 AI 提案 id 批量回查保存状态（历史回放渲染组卡用）：
     * 已保存的提案返回其落库位置（看板/卡片 id 与看板名），未保存的不出现在结果里。
     */
    @GetMapping("/widget-proposal-status")
    public Object proposalStatus(
            @NotBlank(message = "proposal_ids不能为空")
            @RequestParam(name = "proposal_ids") String proposalIds) {
        List<String> ids = new java.util.ArrayList<>();
        for (String id : proposalIds.split(",")) {
            if (!id.isBlank()) {
                ids.add(id.trim());
            }
        }
        return dashboardService.findProposalSaveStatus(requireUserId(), ids);
    }

    /** 当前登录用户 id（/ai-tdc/** 登录即放行，此处兜底校验登录态） */
    private Long requireUserId() {
        Integer userId = currentUserService.getCurrentUserId();
        if (userId == null) {
            throw new IllegalStateException("未登录或登录态失效，请重新登录");
        }
        return userId.longValue();
    }
}
