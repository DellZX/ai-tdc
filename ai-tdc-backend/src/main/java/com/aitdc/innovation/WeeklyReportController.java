package com.aitdc.innovation;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

@RestController
@Validated
@RequestMapping("/ai-tdc/weekly")
public class WeeklyReportController {

    private final InnovationContentService innovationContentService;

    public WeeklyReportController(InnovationContentService innovationContentService) {
        this.innovationContentService = innovationContentService;
    }

    @PostMapping("/generate")
    public Map<String, Object> generate(@Valid @RequestBody WeeklyReportRequest request) {
        Map<String, Object> resp = new LinkedHashMap<>();
        InnovationContentService.WeeklyReportContent content = innovationContentService.buildWeeklyReport();
        resp.put("code", 0);
        resp.put("data", Map.of("content", content.content()));
        return resp;
    }

    public record WeeklyReportRequest(
            @Size(max = 100, message = "topic长度不能超过100")
            String topic) {
    }
}
