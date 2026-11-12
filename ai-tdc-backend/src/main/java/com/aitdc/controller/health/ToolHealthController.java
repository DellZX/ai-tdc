package com.aitdc.controller.health;

import java.util.List;
import java.util.Map;

import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.dto.ToolHealthRecord;
import com.aitdc.service.health.ToolHealthProbeService;
import com.aitdc.service.health.ToolHealthStore;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * 工具可用性探活管理接口（工具健康页后端）。
 *
 * <p>/ai-tdc/ 前缀登录即放行；查询返回异常优先排序的最近探活结果，
 * 手动触发同步执行（携带当前登录态，探活请求复用其 Bearer token）。</p>
 *
 * @author ai-tdc
 * @date 2026-11-12
 */
@RestController
@Validated
@RequestMapping("/ai-tdc/tool-health")
public class ToolHealthController {

    private final ToolHealthStore toolHealthStore;

    private final ToolHealthProbeService toolHealthProbeService;

    public ToolHealthController(ToolHealthStore toolHealthStore,
                                ToolHealthProbeService toolHealthProbeService) {
        this.toolHealthStore = toolHealthStore;
        this.toolHealthProbeService = toolHealthProbeService;
    }

    /** 最近探活结果（异常排前面） */
    @GetMapping("/list")
    public List<ToolHealthRecord> list(
            @Min(1) @Max(500) @RequestParam(name = "limit", defaultValue = "100") Integer limit) {
        return toolHealthStore.listRecent(limit);
    }

    /** 手动触发一轮探活（同步执行，便于管理页即时看到结果） */
    @PostMapping("/run")
    public Map<String, Object> run(
            @Min(1) @Max(100) @RequestParam(name = "limit", defaultValue = "30") Integer limit) {
        return toolHealthProbeService.probe(limit);
    }
}
