package com.aitdc.mcp.tool;

import java.util.List;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.context.AuthContextHolder;
import com.aitdc.model.ScheduledTask;
import com.aitdc.service.mcp.McpToolLogService;
import com.aitdc.service.scheduler.ScheduledTaskService;

/**
 * 定时任务工具集。
 *
 * <p>提供按 cron 创建定时抓取入沙箱任务、查看任务列表、启用/停用、删除的能力，
 * 全部由 {@link ScheduledTaskService} 落库并同步到调度器。</p>
 *
 * @author ai-tdc
 * @date 2026-09-04
 */
@Component
public class SchedulerTools extends LocalToolSupport {

    private final ScheduledTaskService scheduledTaskService;

    public SchedulerTools(McpToolLogService mcpToolLogService,
                          ScheduledTaskService scheduledTaskService) {
        super(mcpToolLogService);
        this.scheduledTaskService = scheduledTaskService;
    }

    @Tool(description = "创建定时抓取任务：按 cron 周期性抓取指定 URL，可选写入数据沙箱数据集。"
            + "当用户要求\"每隔一段时间抓取某个 URL 的数据\"时使用。"
            + "参数：name（任务名称，必填）、cron（cron 表达式，必填，支持 5 段或 6 段，如 0 9 * * * 表示每天9点）、"
            + "target_url（目标抓取 URL，必填，http/https）、target_dataset_id（若需入库请填目标数据集ID，可选）、"
            + "remark（备注，可选）")
    public String createScheduledTask(
            @ToolParam(description = "任务名称") String name,
            @ToolParam(description = "cron 表达式，支持5段或含秒的6段，如 '0 9 * * *' 每天9点") String cron,
            @ToolParam(description = "目标抓取 URL") String targetUrl,
            @ToolParam(description = "目标数据集ID，用于抓取后入库沙箱，可留空", required = false) Long targetDatasetId,
            @ToolParam(description = "任务备注，可选", required = false) String remark) {
        return run("createScheduledTask", "name=" + name + ", cron=" + cron, () -> {
            ScheduledTask task = scheduledTaskService.create(name, "crawl_save", cron,
                targetUrl, targetDatasetId, remark, AuthContextHolder.getUserId(), null);
            return "已创建定时任务（ID=" + task.getId() + "，名称=" + task.getName()
                + "，cron=" + task.getCron() + "，状态=启用，归属当前用户）。"
                + (targetDatasetId != null
                    ? "每次触发将抓取并写入数据集ID=" + targetDatasetId + "。"
                    : " 当前未绑定入库数据集，如需入库请先在 fetch_and_save 创建数据集后补建任务。");
        });
    }

    @Tool(description = "列出当前用户的全部定时任务及其运行状态。"
            + "当用户想查看自己有哪些定时任务、cron 和启用状态时使用。无需参数。")
    public String listScheduledTasks() {
        return run("listScheduledTasks", "", () -> {
            List<ScheduledTask> tasks = scheduledTaskService.listByUser(AuthContextHolder.getUserId());
            if (tasks.isEmpty()) {
                return "当前没有任何定时任务。可通过 create_scheduled_task 创建。";
            }
            StringBuilder sb = new StringBuilder("定时任务列表（归属当前用户）：\n");
            for (ScheduledTask t : tasks) {
                sb.append(" - ID=").append(t.getId())
                  .append("，名称=").append(t.getName())
                  .append("，cron=").append(t.getCron())
                  .append("，状态=").append("enabled".equals(t.getStatus()) ? "启用" : "停用")
                  .append("，最近执行=").append(t.getLastRunAt() == null ? "-" : t.getLastRunAt())
                  .append("\n");
            }
            return sb.toString();
        });
    }

    @Tool(description = "停用指定定时任务（取消其调度，仅限当前用户自己的任务）。"
            + "参数：task_id（任务ID，必填）")
    public String disableScheduledTask(
            @ToolParam(description = "任务ID") Long taskId) {
        return run("disableScheduledTask", "task_id=" + taskId, () ->
            scheduledTaskService.disable(taskId, AuthContextHolder.getUserId())
                ? "已停用定时任务 ID=" + taskId + "。"
                : "未找到属于当前用户的定时任务 ID=" + taskId + "。");
    }

    @Tool(description = "启用指定定时任务（恢复其调度，仅限当前用户自己的任务）。"
            + "参数：task_id（任务ID，必填）")
    public String enableScheduledTask(
            @ToolParam(description = "任务ID") Long taskId) {
        return run("enableScheduledTask", "task_id=" + taskId, () ->
            scheduledTaskService.enable(taskId, AuthContextHolder.getUserId())
                ? "已启用定时任务 ID=" + taskId + "。"
                : "未找到属于当前用户的定时任务 ID=" + taskId + "。");
    }

    @Tool(description = "删除指定定时任务（逻辑删除并取消调度，仅限当前用户自己的任务）。"
            + "参数：task_id（任务ID，必填）")
    public String deleteScheduledTask(
            @ToolParam(description = "任务ID") Long taskId) {
        return run("deleteScheduledTask", "task_id=" + taskId, () ->
            scheduledTaskService.delete(taskId, AuthContextHolder.getUserId())
                ? "已删除定时任务 ID=" + taskId + "。"
                : "未找到属于当前用户的定时任务 ID=" + taskId + "。");
    }
}