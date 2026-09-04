package com.aitdc.mcp.tool;

import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.dto.MusicGenerateResult;
import com.aitdc.service.mcp.McpToolLogService;
import com.aitdc.service.music.MusicService;

/**
 * AI 音乐生成工具，注册为 Spring AI @Tool，使 ChatClient 可自动调用。
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Component
public class MusicTools {

    private static final Logger log = LoggerFactory.getLogger(MusicTools.class);

    private final MusicService musicService;
    private final McpToolLogService mcpToolLogService;

    public MusicTools(MusicService musicService, McpToolLogService mcpToolLogService) {
        this.musicService = musicService;
        this.mcpToolLogService = mcpToolLogService;
    }

    /**
     * 生成 AI 音乐。根据提示词和风格创建音乐生成任务。
     */
    @Tool(description = "生成AI音乐，根据提示词和风格生成音乐，返回音频地址或任务ID")
    public String generateMusic(
            @ToolParam(description = "音乐描述提示词，如：一首轻快的流行歌曲") String prompt,
            @ToolParam(description = "音乐风格，如：pop、rock、electronic、classical", required = false) String style) {
        String input = "prompt=" + prompt + ", style=" + style;
        return executeWithLog("generateMusic", input, () -> {
            MusicGenerateResult result = musicService.generateMusic(prompt, null, null, style, "auto");
            if ("error".equals(result.status())) {
                return "音乐生成失败：" + result.message();
            }
            if (result.audioUrl() != null && !result.audioUrl().isBlank()) {
                return "音乐生成成功，音频地址：" + result.audioUrl();
            }
            return "音乐生成任务已提交，任务ID：" + result.taskId();
        });
    }

    /**
     * 查询音乐生成任务状态。
     */
    @Tool(description = "查询AI音乐生成任务的状态和音频URL")
    public String getMusicStatus(
            @ToolParam(description = "音乐生成任务ID") String taskId) {
        String input = "task_id=" + taskId;
        return executeWithLog("getMusicStatus", input, () -> musicService.getMusicStatus(taskId));
    }

    /**
     * 执行工具并记录调用日志。日志记录失败不影响工具调用结果。
     *
     * @param toolName  工具名称
     * @param input    输入参数描述
     * @param action   实际工具执行逻辑
     * @return 工具执行结果
     */
    private String executeWithLog(String toolName, String input, Supplier<String> action) {
        long start = System.currentTimeMillis();
        try {
            String result = action.get();
            safeLog(toolName, input, result, "success", System.currentTimeMillis() - start, null);
            return result;
        } catch (RuntimeException e) {
            safeLog(toolName, input, null, "failed", System.currentTimeMillis() - start, e.getMessage());
            throw e;
        }
    }

    private void safeLog(String toolName, String input, String output, String status,
                         long durationMs, String errorMsg) {
        try {
            mcpToolLogService.log(toolName, input, output, status, durationMs, "ChatClient", errorMsg);
        } catch (RuntimeException ignored) {
            // 日志记录失败不影响工具调用
            log.warn("tool log failed,不影响主流程", ignored);
        }
    }
}
