package com.aitdc.controller.rag;

import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.aitdc.rag.RagService;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import reactor.core.publisher.Flux;

/**
 * RAG 检索增强生成控制器。
 *
 * <p>提供文档上传、RAG 对话、向量库状态查询等接口。
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@RestController
@RequestMapping("/ai-tdc/rag")
public class RagController {

    private final RagService ragService;

    public RagController(RagService ragService) {
        this.ragService = ragService;
    }

    /**
     * 上传文本文件到向量库。
     *
     * @param file 文本文件（txt/md 等）
     * @return 上传结果
     */
    @PostMapping("/upload")
    public ResponseEntity<String> upload(@RequestParam("file") MultipartFile file) throws Exception {
        return ResponseEntity.ok(ragService.uploadDocument(file));
    }

    /**
     * 上传纯文本到向量库。
     *
     * @param request 包含 content 和 filename 的请求体
     * @return 上传结果
     */
    @PostMapping("/upload-text")
    public ResponseEntity<String> uploadText(@RequestBody UploadTextRequest request) {
        return ResponseEntity.ok(ragService.uploadText(request.content(), request.filename()));
    }

    /**
     * RAG 增强对话（SSE 流式返回）。
     *
     * @param request 包含 query 的请求体
     * @return SSE 流式响应
     */
    @PostMapping(value = "/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> chat(@RequestBody RagChatRequest request) {
        return ragService.ragChat(request.query());
    }

    /**
     * 查询向量库状态。
     */
    @GetMapping("/status")
    public Map<String, Object> status() {
        return ragService.getStatus();
    }

    /**
     * 清空向量库。
     */
    @DeleteMapping("/clear")
    public ResponseEntity<String> clear() {
        return ResponseEntity.ok(ragService.clear());
    }

    /**
     * 文本上传请求体。
     */
    public record UploadTextRequest(
        @NotBlank(message = "文本内容不能为空")
        @Size(max = 50000, message = "文本内容不超过50000字符")
        String content,

        @Size(max = 100, message = "文件名不超过100字符")
        String filename
    ) {}

    /**
     * RAG 对话请求体。
     */
    public record RagChatRequest(
        @NotBlank(message = "查询内容不能为空")
        @Size(max = 500, message = "查询内容不超过500字符")
        String query
    ) {}
}
