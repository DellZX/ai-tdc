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
     */
    public ScheduledTask create(String name, String taskType, String cron,
                                String targetUrl, Long targetDatasetId,
                                String remark, String createdBy) {
        ScheduledTask task = new ScheduledTask();
        task.setName(name.trim());
        task.setTaskType(taskType);
        task.setCron(cron.trim());
        task.setTargetUrl(targetUrl);
        task.setTargetDatasetId(targetDatasetId);
        task.setRemark(remark);
        task.setStatus(STATUS_ENABLED);
        task.setCreatedBy(StringUtils.hasText(createdBy) ? createdBy : "ai-tdc");
        taskMapper.insert(task);
        schedulerManager.registerTask(task);
        return task;
    }

    /**
     * 查询全部定时任务。
     */
    public List<ScheduledTask> list() {
        return taskMapper.selectAll();
    }

    /**
     * 启用指定任务。
     */
    public boolean enable(Long id) {
        ScheduledTask task = taskMapper.selectById(id);
        if (task == null) {
            return false;
        }
        taskMapper.updateStatus(id, STATUS_ENABLED);
        task.setStatus(STATUS_ENABLED);
        schedulerManager.registerTask(task);
        return true;
    }

    /**
     * 停用指定任务并取消调度。
     */
    public boolean disable(Long id) {
        ScheduledTask task = taskMapper.selectById(id);
        if (task == null) {
            return false;
        }
        taskMapper.updateStatus(id, STATUS_DISABLED);
        schedulerManager.cancelTask(id);
        return true;
    }

    /**
     * 删除指定任务（逻辑删除并取消调度）。
     */
    public boolean delete(Long id) {
        if (taskMapper.softDelete(id) > 0) {
            schedulerManager.cancelTask(id);
            return true;
        }
        return false;
    }
}