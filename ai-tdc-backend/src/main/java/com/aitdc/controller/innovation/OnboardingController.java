package com.aitdc.controller.innovation;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.validation.annotation.Validated;

import com.aitdc.vo.OnboardingGuideContent;
import com.aitdc.service.innovation.InnovationContentService;

import jakarta.validation.constraints.Size;

@RestController
@Validated
@RequestMapping("/ai-tdc/onboarding")
public class OnboardingController {

    private final InnovationContentService innovationContentService;

    public OnboardingController(InnovationContentService innovationContentService) {
        this.innovationContentService = innovationContentService;
    }

    @GetMapping("/guide")
    public Map<String, Object> guide(
            @RequestParam(name = "topic", defaultValue = "ai-tdc") @Size(max = 100) String topic) {
        Map<String, Object> resp = new LinkedHashMap<>();
        OnboardingGuideContent content = innovationContentService.buildOnboardingGuide(topic);
        resp.put("code", 0);
        resp.put("data", Map.of(
                "topic", content.topic(),
                "topicLabel", content.topicLabel(),
                "content", content.content()));
        return resp;
    }
}
