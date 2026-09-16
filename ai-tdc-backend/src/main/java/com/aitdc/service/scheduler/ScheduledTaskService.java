package com.aitdc.service.scheduler;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import com.aitdc.mapper.ScheduledTaskMapper;
import com.aitdc.model.ScheduledTask;

/**
 * 定时任务配置服务。
 *
 * <p>负责定时任务的增删改查与启用/停用，并把变更同步到 {@link TaskSchedulerManager}
 * 实时更新调度器。任务一旦创建即为 enabled，重启后从库恢复。</p>
 *
 * @author ai-tdc
 * @date 2026-09-04
 */
@Service
public class ScheduledTaskService {

    private static final String STATUS_ENABLED = "enabled";
    private static final String STATUS_DISABLED = "disabled";

    private final ScheduledTaskMapper taskMapper;
    private final TaskSchedulerManager schedulerManager;

    public ScheduledTaskService(ScheduledTaskMapper taskMapper,
                                TaskSchedulerManager schedulerManager) {
        this.taskMapper = taskMapper;
        this.schedulerManager = schedulerManager;
    }

    /**
     * 新建一个启用的定时任务并注册进调度器。
     *
     * @param userId 归属用户ID；对话工具调用时传当前认证用户
     */
    public ScheduledTask create(String name, String taskType, String cron,
                                String targetUrl, Long targetDatasetId, Boolean saveData,
                                String remark, Integer userId, String createdBy) {
        ScheduledTask task = new ScheduledTask();
        task.setName(name.trim());
        task.setTaskType(taskType);
        task.setCron(cron.trim());
        task.setTargetUrl(targetUrl);
        task.setTargetDatasetId(targetDatasetId);
        task.setSaveData(saveData == null || saveData);
        task.setUserId(userId);
        task.setRemark(remark);
        task.setStatus(STATUS_ENABLED);
        task.setCreatedBy(StringUtils.hasText(createdBy) ? createdBy : String.valueOf(userId));
        taskMapper.insert(task);
        schedulerManager.registerTask(task);
        return task;
    }

    /**
     * 查询当前用户的全部定时任务。
     */
    public List<ScheduledTask> listByUser(Integer userId) {
        return userId == null ? List.of() : taskMapper.selectByUserId(userId);
    }

    /**
     * 启用指定任务（仅归属用户，否则返回 false）。
     */
    public boolean enable(Long id, Integer userId) {
        if (taskMapper.selectByIdAndUser(id, userId) == null) {
            return false;
        }
        taskMapper.updateStatus(id, STATUS_ENABLED, userId);
        ScheduledTask refreshed = taskMapper.selectByIdAndUser(id, userId);
        if (refreshed != null) {
            schedulerManager.registerTask(refreshed);
        }
        return true;
    }

    /**
     * 停用指定任务并取消调度（仅归属用户，否则返回 false）。
     */
    public boolean disable(Long id, Integer userId) {
        if (taskMapper.selectByIdAndUser(id, userId) == null) {
            return false;
        }
        taskMapper.updateStatus(id, STATUS_DISABLED, userId);
        schedulerManager.cancelTask(id);
        return true;
    }

    /**
     * 手动立即执行一次指定任务（仅归属用户，与启用状态无关，不影响调度计划）。
     *
     * @return null 表示任务不存在；true/false 为执行结果
     */
    public Boolean runNow(Long id, Integer userId) {
        ScheduledTask task = taskMapper.selectByIdAndUser(id, userId);
        return task == null ? null : schedulerManager.executeTask(task);
    }

    /**
     * 删除指定任务（逻辑删除并取消调度，仅归属用户，否则返回 false）。
     */
    public boolean delete(Long id, Integer userId) {
        if (taskMapper.softDelete(id, userId) > 0) {
            schedulerManager.cancelTask(id);
            return true;
        }
        return false;
    }
}