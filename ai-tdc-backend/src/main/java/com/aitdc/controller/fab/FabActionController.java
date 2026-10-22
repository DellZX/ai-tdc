package com.aitdc.controller.fab;

import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.dto.FabActionSaveRequest;
import com.aitdc.model.FabAction;
import com.aitdc.service.fab.FabActionService;
import com.aitdc.service.permission.CurrentUserService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;

/**
 * 悬浮球功能点管理接口。
 *
 * <p>路径前缀 /ai-tdc/fab（/ai-tdc/ 前缀登录即放行，细粒度权限在本层做）：</p>
 * <ul>
 *   <li>GET /actions：悬浮球展示列表（所有登录用户，仅启用项）</li>
 *   <li>GET /actions/all：管理列表（fab-manage 权限或 admin，含停用项）</li>
 *   <li>POST /actions：新增/编辑（fab-manage 权限或 admin）</li>
 *   <li>DELETE /actions/{id}：逻辑删除（fab-manage 权限或 admin）</li>
 * </ul>
 *
 * @author ai-tdc
 * @date 2026-10-21
 */
@RestController
@RequestMapping("/ai-tdc/fab")
@org.springframework.validation.annotation.Validated
public class FabActionController {

    private final FabActionService fabActionService;
    private final CurrentUserService currentUserService;

    public FabActionController(FabActionService fabActionService,
                               CurrentUserService currentUserService) {
        this.fabActionService = fabActionService;
        this.currentUserService = currentUserService;
    }

    /** 悬浮球展示列表：所有登录用户可见（仅启用项，按 sort_order 排序） */
    @GetMapping("/actions")
    public List<FabAction> listEnabled() {
        return fabActionService.listEnabled();
    }

    /** 管理列表：仅 fab-manage 权限或 admin（含停用项） */
    @GetMapping("/actions/all")
    public List<FabAction> listAll() {
        requireManagePermission();
        return fabActionService.listAll();
    }

    /** 新增/编辑：仅 fab-manage 权限或 admin */
    @PostMapping("/actions")
    public FabAction save(@Valid @RequestBody FabActionSaveRequest request) {
        requireManagePermission();
        return fabActionService.save(request);
    }

    /** 逻辑删除：仅 fab-manage 权限或 admin */
    @DeleteMapping("/actions/{id}")
    public Map<String, Object> delete(@Positive @PathVariable("id") Long id) {
        requireManagePermission();
        fabActionService.delete(id);
        return Map.of("deleted", true);
    }

    /** 管理权限判定：权限码或 admin 角色任一命中即放行 */
    private void requireManagePermission() {
        if (!currentUserService.hasPermission(CurrentUserService.FAB_MANAGE_PERMISSION)
                && !currentUserService.isAdmin()) {
            throw new IllegalStateException("无悬浮球管理权限（需要 ai-tdc:fab-manage 或 admin 角色）");
        }
    }
}
