package com.aitdc.innovation;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.client.TdcApiClient;

@RestController
@RequestMapping("/ai-tdc/morning")
public class MorningBriefController {

    private final TdcApiClient tdcApiClient;
    private final ChatClient chatClient;

    public MorningBriefController(TdcApiClient tdcApiClient, ChatClient chatClient) {
        this.tdcApiClient = tdcApiClient;
        this.chatClient = chatClient;
    }

    @GetMapping("/today")
    public Map<String, Object> today() {
        Map<String, Object> resp = new LinkedHashMap<>();
        String today = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy年MM月dd日"));
        String fallbackContent = "# 音乐早报 - " + today + "\n\n" +
            "## 今日概览\n\n" +
            "- 系统运行正常\n" +
            "- 今日暂无实时榜单数据（TDC服务未连接）\n\n" +
            "## 建议\n\n" +
            "- 请连接TDC内网服务获取实时热歌榜和抖音趋势\n" +
            "- 可以上传企业文档到知识库，提升AI回答准确性\n";
        resp.put("code", 0);
        resp.put("data", Map.of("date", today, "content", fallbackContent));
        return resp;
    }
}
