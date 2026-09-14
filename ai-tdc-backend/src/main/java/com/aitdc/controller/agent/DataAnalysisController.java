package com.aitdc.controller.agent;

import java.util.List;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.dto.DataAnalysisRequest;
import com.aitdc.vo.AgentInfo;

import jakarta.validation.Valid;
import reactor.core.publisher.Flux;

/**
 * 数据分析 Agent 控制器。
 * 提供 SSE 流式数据分析和可用 Agent 列表查询接口。
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Validated
@RestController
@RequestMapping("/ai-tdc/agent")
public class DataAnalysisController {

    private static final String AGENT_NAME = "data-analysis";

    private static final String AGENT_DISPLAY_NAME = "数据分析 Agent";

    private static final String AGENT_DESCRIPTION = "音乐数据智能问答 Agent，支持榜单、监控、抖音、版权数据分析";

    private static final String AGENT_ENDPOINT = "/ai-tdc/agent/data-analysis";

    private final ChatClient dataAnalysisChatClient;

    public DataAnalysisController(@Qualifier("dataAnalysisChatClient") ChatClient dataAnalysisChatClient) {
        this.dataAnalysisChatClient = dataAnalysisChatClient;
    }

    /**
     * 数据分析 SSE 流式接口。
     * 接收用户查询请求，通过数据分析 ChatClient 流式返回分析结果。
     *
     * @param request 数据分析请求，包含查询内容和分析类型
     * @return 流式分析文本
     */
    @PostMapping(value = "/data-analysis", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> dataAnalysis(@Valid @RequestBody DataAnalysisRequest request,
            jakarta.servlet.http.HttpServletResponse servletResponse) {
        // Cache-Control no-transform:禁止中间层(如前端 dev-server gzip 中间件)改写/缓冲响应体
        servletResponse.setHeader(org.springframework.http.HttpHeaders.CACHE_CONTROL,
            "no-cache, no-store, max-age=0, must-revalidate, no-transform");
        // X-Accel-Buffering: no:通知链路上所有 nginx 反代对本响应禁用缓冲,保证 chunk 立即透传
        servletResponse.setHeader("X-Accel-Buffering", "no");
        String userPrompt = (request.analysisType() == null || request.analysisType().isBlank())
            ? request.query()
            : "【分析类型：" + request.analysisType() + "】" + request.query();
        return dataAnalysisChatClient.prompt()
            .user(userPrompt)
            .stream()
            .content();
    }

    /**
     * 查询可用 Agent 列表。
     *
     * @return Agent 信息列表
     */
    @GetMapping("/agents")
    public List<AgentInfo> agents() {
        return List.of(new AgentInfo(
            AGENT_NAME,
            AGENT_DISPLAY_NAME,
            AGENT_DESCRIPTION,
            AGENT_ENDPOINT
        ));
    }
}
