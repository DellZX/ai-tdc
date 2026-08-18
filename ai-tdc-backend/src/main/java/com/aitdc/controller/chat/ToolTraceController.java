package com.aitdc.controller.chat;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.vo.ToolTraceStat;
import com.aitdc.service.mcp.McpToolLogService;

/**
 * 工具调用聚合统计接口。
 *
 * <p>按 tool_name 维度统计耗时、失败率、参数缺失率、P95 耗时等，
 * 用于排障"哪个工具最近失败率上升"、"哪个工具 P95 慢"。</p>
 */
@RestController
@Validated
@RequestMapping("/ai-tdc/tool-trace")
public class ToolTraceController {

    private final McpToolLogService mcpToolLogService;

    public ToolTraceController(McpToolLogService mcpToolLogService) {
        this.mcpToolLogService = mcpToolLogService;
    }

    /**
     * 查询工具调用聚合统计。
     *
     * @param startTime 开始时间（含），ISO.DATE_TIME 格式，可空
     * @param endTime   结束时间（不含），ISO.DATE_TIME 格式，可空；半开区间 [start, end)
     * @return 按 tool_name 聚合的统计列表，按 total_calls 倒序
     */
    @GetMapping("/stats")
    public List<ToolTraceStat> stats(
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            @RequestParam(name = "start_time", required = false) LocalDateTime startTime,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            @RequestParam(name = "end_time", required = false) LocalDateTime endTime) {
        return mcpToolLogService.toolStats(startTime, endTime);
    }
}
