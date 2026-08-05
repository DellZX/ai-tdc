package com.aitdc.controller.auth;

import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.service.permission.AuthApplicationService;
import com.aitdc.service.permission.AuthApplicationService.AuthActionResult;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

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

    public record LocalLoginRequest(
            @NotBlank(message = "email不能为空")
            @Size(max = 100, message = "email长度不能超过100")
            String email,
            @NotBlank(message = "password不能为空")
            @Size(max = 100, message = "password长度不能超过100")
            String password) {
    }

    public record EmailCaptchaRequest(
            @NotBlank(message = "email不能为空")
            @Size(max = 100, message = "email长度不能超过100")
            @Pattern(regexp = "^[^\\s@]+@taihe\\.com$", message = "邮箱后缀必须是 @taihe.com")
            String email) {
    }

    public record LoginRequest(
            @NotBlank(message = "email不能为空")
            @Size(max = 100, message = "email长度不能超过100")
            @Pattern(regexp = "^[^\\s@]+@taihe\\.com$", message = "邮箱后缀必须是 @taihe.com")
            String email,
            @NotBlank(message = "captcha不能为空")
            @Size(max = 20, message = "captcha长度不能超过20")
            String captcha) {
    }
}
