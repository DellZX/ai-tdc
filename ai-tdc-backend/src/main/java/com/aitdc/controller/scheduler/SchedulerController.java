package com.aitdc.controller.scheduler;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.dto.CreateScheduledTaskRequest;
import com.aitdc.vo.ScheduledTaskVo;
import com.aitdc.service.permission.CurrentUserService;
import com.aitdc.service.scheduler.ScheduledTaskService;

import jakarta.validation.Valid;

/**
 * 定时任务管理接口（当前用户自己的定时抓取任务）。
 *
 * <p>所有读写都按当前登录用户隔离：列表只返回本人任务，
 * 启用/停用/删除均做归属校验，越权返回 404。</p>
 *
 * @author ai-tdc
 * @date 2026-09-04
 */
@RestController
@Validated
@RequestMapping("/ai-tdc/scheduler")
public class SchedulerController {

    private final ScheduledTaskService scheduledTaskService;
    private final CurrentUserService currentUserService;

    public SchedulerController(ScheduledTaskService scheduledTaskService,
                               CurrentUserService currentUserService) {
        this.scheduledTaskService = scheduledTaskService;
        this.currentUserService = currentUserService;
    }

    /**
     * 查询当前用户的定时任务列表。
     */
    @GetMapping("/tasks")
    public List<ScheduledTaskVo> listTasks() {
        Integer userId = currentUserService.getCurrentUserId();
        return scheduledTaskService.listByUser(userId).stream()
            .map(ScheduledTaskVo::from)
            .toList();
    }

    /**
     * 新建定时任务（crawl_save 类型），归属当前用户。
     */
    @PostMapping("/tasks")
    public ResponseEntity<ScheduledTaskVo> createTask(@Valid @RequestBody CreateScheduledTaskRequest request) {
        Integer userId = currentUserService.getCurrentUserId();
        if (userId == null) {
            return ResponseEntity.status(401).build();
        }
        var task = scheduledTaskService.create(
            request.name(), "crawl_save", request.cron(), request.targetUrl(),
            request.targetDatasetId(), request.saveData(), request.remark(), userId, null);
        return ResponseEntity.ok(ScheduledTaskVo.from(task));
    }

    /**
     * 停用指定任务（仅归属用户）。
     */
    @PostMapping("/tasks/{id}/disable")
    public ResponseEntity<Void> disableTask(@PathVariable Long id) {
        Integer userId = currentUserService.getCurrentUserId();
        return scheduledTaskService.disable(id, userId)
            ? ResponseEntity.ok().build() : ResponseEntity.notFound().build();
    }

    /**
     * 启用指定任务（仅归属用户）。
     */
    @PostMapping("/tasks/{id}/enable")
    public ResponseEntity<Void> enableTask(@PathVariable Long id) {
        Integer userId = currentUserService.getCurrentUserId();
        return scheduledTaskService.enable(id, userId)
            ? ResponseEntity.ok().build() : ResponseEntity.notFound().build();
    }

    /**
     * 手动立即执行一次指定任务（仅归属用户，不影响调度计划）。
     */
    @PostMapping("/tasks/{id}/run")
    public ResponseEntity<Void> runTaskNow(@PathVariable Long id) {
        Integer userId = currentUserService.getCurrentUserId();
        Boolean result = scheduledTaskService.runNow(id, userId);
        if (result == null) {
            return ResponseEntity.notFound().build();
        }
        // 执行失败（如抓取异常）返回 500，前端据此提示
        return Boolean.TRUE.equals(result)
            ? ResponseEntity.ok().build() : ResponseEntity.internalServerError().build();
    }

    /**
     * 删除指定任务（逻辑删除，仅归属用户）。
     */
    @DeleteMapping("/tasks/{id}")
    public ResponseEntity<Void> deleteTask(@PathVariable Long id) {
        Integer userId = currentUserService.getCurrentUserId();
        return scheduledTaskService.delete(id, userId)
            ? ResponseEntity.ok().build() : ResponseEntity.notFound().build();
    }
}