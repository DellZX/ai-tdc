package com.aitdc.controller.chat;

import java.util.List;

import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.service.chat.ChatApplicationService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import reactor.core.publisher.Flux;

@RestController
@Validated
@RequestMapping("/ai-tdc/chat")
public class ChatController {

    private final ChatApplicationService chatApplicationService;

    public ChatController(ChatApplicationService chatApplicationService) {
        this.chatApplicationService = chatApplicationService;
    }

    @PostMapping(value = "/send", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> send(
            @Valid @RequestBody ChatRequest request,
            @RequestHeader(value = "Authorization", required = false) String authHeader) {
        return chatApplicationService.send(request, authHeader);
    }

    @GetMapping("/history")
    public List<ChatHistoryVo> history(
            @RequestParam(name = "session_id") @Size(max = 100) String sessionId,
            @RequestParam(name = "limit", defaultValue = "50") @Positive Integer limit) {
        return chatApplicationService.history(sessionId, limit).stream()
            .map(ChatHistoryVo::from)
            .toList();
    }

    @GetMapping("/sessions")
    public List<ChatHistoryVo> sessions(
            @RequestParam(name = "limit", defaultValue = "50") @Positive Integer limit) {
        return chatApplicationService.sessions(limit).stream()
            .map(ChatHistoryVo::from)
            .toList();
    }

    @DeleteMapping("/sessions/{sessionId}")
    public void clearSession(
            @PathVariable @Size(max = 100) String sessionId) {
        chatApplicationService.clearSession(sessionId);
    }
}
