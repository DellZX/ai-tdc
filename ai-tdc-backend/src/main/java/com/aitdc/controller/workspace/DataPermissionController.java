package com.aitdc.controller.workspace;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.dto.PermissionApplyRequest;
import com.aitdc.service.permission.CurrentUserService;
import com.aitdc.service.workspace.DataPermissionService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;

/**
 * 数据权限申请接口。
 *
 * <p>申请原表只读权限：发起申请 / 我的申请列表 / 撤销；审批（管理员）放本 Controller
 * 由 {@code currentUserService.getCurrentUserId() == adminUserId} 校验身份。</p>
 */
@RestController
@Validated
@RequestMapping("/ai-tdc/data-permissions")
public class DataPermissionController {

    private final DataPermissionService dataPermissionService;
    private final CurrentUserService currentUserService;

    public DataPermissionController(DataPermissionService dataPermissionService,
                                    CurrentUserService currentUserService) {
        this.dataPermissionService = dataPermissionService;
        this.currentUserService = currentUserService;
    }

    @PostMapping
    public Map<String, Object> apply(@Valid @RequestBody PermissionApplyRequest request) {
        Integer userId = currentUserService.getCurrentUserId();
        if (userId == null) {
            return err(401, "请先登录");
        }
        int status = dataPermissionService.apply(userId, request.tableName(), request.purpose());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("status", status);
        data.put("statusText", statusText(status));
        return ok(data);
    }

    @GetMapping
    public Map<String, Object> list() {
        Integer userId = currentUserService.getCurrentUserId();
        if (userId == null) {
            return err(401, "请先登录");
        }
        List<Map<String, Object>> data = dataPermissionService.listByUser(userId).stream()
            .map(dataPermissionService::toPermissionView)
            .toList();
        return ok(data);
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> cancel(@Positive @PathVariable Integer id) {
        Integer userId = currentUserService.getCurrentUserId();
        if (userId == null) {
            return err(401, "请先登录");
        }
        boolean cancelled = dataPermissionService.cancel(userId, id);
        if (!cancelled) {
            return err(400, "仅能撤销自己的待审批申请");
        }
        return ok("撤销成功");
    }

    @PostMapping("/{id}/approve")
    public Map<String, Object> approve(@Positive @PathVariable Integer id) {
        if (!isAdmin()) {
            return err(403, "仅管理员可审批");
        }
        dataPermissionService.approve(id);
        return ok("已通过");
    }

    @PostMapping("/{id}/reject")
    public Map<String, Object> reject(@Positive @PathVariable Integer id) {
        if (!isAdmin()) {
            return err(403, "仅管理员可审批");
        }
        dataPermissionService.reject(id);
        return ok("已拒绝");
    }

    private boolean isAdmin() {
        Integer userId = currentUserService.getCurrentUserId();
        return userId != null && userId == dataPermissionService.getAdminUserId();
    }

    private String statusText(int status) {
        return switch (status) {
            case DataPermissionService.STATUS_PENDING -> "待审批";
            case DataPermissionService.STATUS_APPROVED -> "已通过";
            case DataPermissionService.STATUS_REJECTED -> "已拒绝";
            default -> "未知";
        };
    }

    private Map<String, Object> err(int code, String message) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("code", code);
        resp.put("message", message);
        return resp;
    }

    private Map<String, Object> ok(Object data) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("code", 0);
        resp.put("message", "success");
        resp.put("data", data);
        return resp;
    }
}