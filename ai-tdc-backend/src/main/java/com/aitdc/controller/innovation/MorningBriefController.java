package com.aitdc.controller.innovation;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.validation.annotation.Validated;

import com.aitdc.vo.MorningBriefContent;
import com.aitdc.service.innovation.InnovationContentService;

@RestController
@Validated
@RequestMapping("/ai-tdc/morning")
public class MorningBriefController {

    private final InnovationContentService innovationContentService;

    public MorningBriefController(InnovationContentService innovationContentService) {
        this.innovationContentService = innovationContentService;
    }

    @GetMapping("/today")
    public Map<String, Object> today() {
        Map<String, Object> resp = new LinkedHashMap<>();
        MorningBriefContent content = innovationContentService.buildMorningBrief();
        resp.put("code", 0);
        resp.put("data", Map.of("date", content.date(), "content", content.content()));
        return resp;
    }
}
