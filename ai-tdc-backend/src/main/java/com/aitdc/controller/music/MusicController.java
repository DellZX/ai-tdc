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

import com.aitdc.dto.MusicGenerateRequest;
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
     * 创建 AI 音乐生成任务。
     *
     * @param request 音乐生成请求
     * @return MiniMax API 响应（包含 task_id）
     */
    @PostMapping("/generate")
    public ResponseEntity<String> generate(@Valid @RequestBody MusicGenerateRequest request) {
        String result = musicService.generateMusic(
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
