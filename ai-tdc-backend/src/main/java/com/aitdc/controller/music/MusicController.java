package com.aitdc.controller.music;

import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.validation.annotation.Validated;

import com.aitdc.dto.CoverRequest;
import com.aitdc.dto.MusicGenerateRequest;
import com.aitdc.dto.MusicGenerateResult;
import com.aitdc.service.music.MusicService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * AI 音乐生成控制器。
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@RestController
@Validated
@RequestMapping("/ai-tdc/music")
public class MusicController {

    private final MusicService musicService;

    public MusicController(MusicService musicService) {
        this.musicService = musicService;
    }

    /**
     * 创建 AI 音乐生成任务（同步返回音频直链）。
     *
     * @param request 音乐生成请求
     * @return 结构化结果（含 audio_url 或友好错误）
     */
    @PostMapping("/generate")
    public ResponseEntity<MusicGenerateResult> generate(@Valid @RequestBody MusicGenerateRequest request) {
        MusicGenerateResult result = musicService.generateMusic(
            request.prompt(), request.lyrics(), request.title(), request.style(), request.mode());
        return ResponseEntity.ok(result);
    }

    /**
     * 查询音乐生成任务状态。
     *
     * @param taskId MiniMax 任务 ID
     * @return 任务状态和音频 URL
     */
    @GetMapping("/status/{taskId}")
    public ResponseEntity<String> status(@PathVariable @Size(max = 100) String taskId) {
        return ResponseEntity.ok(musicService.getMusicStatus(taskId));
    }

    /**
     * 翻唱前处理：传入参考音频 URL，返回可用于翻唱生成的 cover_feature_id（24h 有效）。
     *
     * @param request 含参考音频 URL(double)的请求体
     * @return 翻唱特征 ID；账户无权调用时返回含 error 信息的体
     */
    @PostMapping("/cover")
    public ResponseEntity<Map<String, String>> coverPreprocess(@Valid @RequestBody CoverRequest request) {
        try {
            String featureId = musicService.coverPreprocess(request.audioUrl());
            return ResponseEntity.ok(Map.of("cover_feature_id", featureId));
        } catch (RuntimeException e) {
            // 与 /generate 的 status=error 形态保持一致，避免 4xx/5xx 裸体
            return ResponseEntity.ok(Map.of("status", "error", "message", e.getMessage()));
        }
    }

    /**
     * 分页查询音乐生成历史。
     *
     * @param pageNum  页码（默认1）
     * @param pageSize 每页条数（默认10）
     * @return 历史记录列表
     */
    @GetMapping("/history")
    public Map<String, Object> history(
            @Positive @RequestParam(name = "page_num", defaultValue = "1") Integer pageNum,
            @Min(1) @Max(100) @RequestParam(name = "page_size", defaultValue = "10") Integer pageSize) {
        return musicService.getMusicHistory(pageNum, pageSize);
    }
}
