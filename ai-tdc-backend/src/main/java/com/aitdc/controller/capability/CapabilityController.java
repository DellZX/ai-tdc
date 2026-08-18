package com.aitdc.controller.capability;

import java.util.List;

import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.vo.CapabilityApiInfo;
import com.aitdc.vo.CapabilityToolDescription;
import com.aitdc.service.permission.CapabilityApplicationService;

@RestController
@Validated
@RequestMapping("/ai-tdc/capabilities")
public class CapabilityController {

    private final CapabilityApplicationService capabilityApplicationService;

    public CapabilityController(CapabilityApplicationService capabilityApplicationService) {
        this.capabilityApplicationService = capabilityApplicationService;
    }

    @GetMapping("/my-apis")
    public List<CapabilityApiInfo> myApis(Authentication authentication) {
        return capabilityApplicationService.listMyApis(authentication);
    }

    @GetMapping("/my-tools")
    public List<CapabilityToolDescription> myTools(Authentication authentication) {
        return capabilityApplicationService.listMyTools(authentication);
    }
}
