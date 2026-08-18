package com.aitdc.controller.innovation;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.validation.annotation.Validated;

import com.aitdc.dto.WeeklyReportRequest;
import com.aitdc.vo.WeeklyReportContent;
import com.aitdc.service.innovation.InnovationContentService;

import jakarta.validation.Valid;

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
        WeeklyReportContent content = innovationContentService.buildWeeklyReport();
        resp.put("code", 0);
        resp.put("data", Map.of("content", content.content()));
        return resp;
    }
}
