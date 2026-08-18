package com.aitdc.controller.auth;

import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.dto.EmailCaptchaRequest;
import com.aitdc.dto.LocalLoginRequest;
import com.aitdc.dto.LoginRequest;
import com.aitdc.dto.AuthActionResult;
import com.aitdc.service.permission.AuthApplicationService;

import jakarta.validation.Valid;

@RestController
@Validated
@RequestMapping("/ai-tdc/auth")
public class AuthController {

    private final AuthApplicationService authApplicationService;

    public AuthController(AuthApplicationService authApplicationService) {
        this.authApplicationService = authApplicationService;
    }

    @PostMapping("/local-login")
    public ResponseEntity<Object> localLogin(@Valid @RequestBody LocalLoginRequest request) {
        return toResponse(authApplicationService.localLogin(request.email(), request.password()));
    }

    @PostMapping("/send-captcha")
    public ResponseEntity<Object> sendCaptcha(@Valid @RequestBody EmailCaptchaRequest request) {
        return toResponse(authApplicationService.sendCaptcha(request.email()));
    }

    @PostMapping("/login")
    public ResponseEntity<Object> login(@Valid @RequestBody LoginRequest request) {
        return toResponse(authApplicationService.login(request.email(), request.captcha()));
    }

    private ResponseEntity<Object> toResponse(AuthActionResult result) {
        return ResponseEntity.status(result.status()).body(result.body());
    }
}
