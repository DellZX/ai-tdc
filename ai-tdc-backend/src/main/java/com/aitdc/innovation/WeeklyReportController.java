package com.aitdc.innovation;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.client.TdcApiClient;
import com.aitdc.model.McpToolLog;
import com.aitdc.service.mcp.McpToolLogService;

@RestController
@RequestMapping("/ai-tdc/weekly")
public class WeeklyReportController {

    private final McpToolLogService mcpToolLogService;
    private final TdcApiClient tdcApiClient;
    private final ChatClient chatClient;

    public WeeklyReportController(McpToolLogService mcpToolLogService,
                                  TdcApiClient tdcApiClient,
                                  ChatClient chatClient) {
        this.mcpToolLogService = mcpToolLogService;
        this.tdcApiClient = tdcApiClient;
        this.chatClient = chatClient;
    }

    @PostMapping("/generate")
    public Map<String, Object> generate(@RequestBody Map<String, String> req) {
        Map<String, Object> resp = new LinkedHashMap<>();
        String fallbackContent = "# AI周报\n\n" +
            "## 本周概览\n\n" +
            "- 欢迎使用AI-TDC智能工作台\n" +
            "- 本周为初始使用阶段，建议多尝试对话、知识库、Skill社区等功能\n\n" +
            "## 功能建议\n\n" +
            "- **知识库**：上传企业专业文档，提升AI回答准确性\n" +
            "- **Skill社区**：发现并安装有用的AI技能\n" +
            "- **数据沙箱**：连接TDC后可进行数据分析和看板制作\n" +
            "- **对话助手**：选择知识库后进行专业问答\n\n" +
            "## 下周规划\n\n" +
            "- 完善企业知识库建设\n" +
            "- 探索适合业务场景的Skill\n" +
            "- 积累工具使用数据以生成更精准的周报\n";
        resp.put("code", 0);
        resp.put("data", Map.of("content", fallbackContent));
        return resp;
    }
}
