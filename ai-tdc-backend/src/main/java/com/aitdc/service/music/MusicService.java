package com.aitdc.service.music;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.aitdc.client.MiniMaxClient;
import com.aitdc.mapper.MusicHistoryMapper;
import com.aitdc.model.MusicHistory;

/**
 * AI 音乐生成服务，封装 MiniMax API 调用与历史记录管理。
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Service
public class MusicService {

    private static final String STATUS_PENDING = "pending";
    private static final String MINIMAX_MODEL = "music-2.7";

    private final MiniMaxClient miniMaxClient;
    private final MusicHistoryMapper musicHistoryMapper;

    public MusicService(MiniMaxClient miniMaxClient, MusicHistoryMapper musicHistoryMapper) {
        this.miniMaxClient = miniMaxClient;
        this.musicHistoryMapper = musicHistoryMapper;
    }

    /**
     * 创建音乐生成任务，保存历史记录并返回 MiniMax API 响应。
     *
     * @param prompt 音乐描述提示词
     * @param lyrics 自定义歌词（可选）
     * @param title  歌曲标题（可选）
     * @param style  音乐风格（可选）
     * @param mode   生成模式（custom/auto）
     * @return MiniMax API 返回的 JSON 字符串
     */
    public String generateMusic(String prompt, String lyrics, String title, String style, String mode) {
        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("model", MINIMAX_MODEL);
        requestBody.put("prompt", prompt);
        if (lyrics != null) {
            requestBody.put("lyrics", lyrics);
        }
        if (title != null) {
            requestBody.put("title", title);
        }
        if (style != null) {
            requestBody.put("style", style);
        }
        requestBody.put("mode", mode != null ? mode : "auto");

        String response = miniMaxClient.createMusicTask(requestBody);

        // 保存历史记录
        MusicHistory record = new MusicHistory();
        record.setPrompt(prompt);
        record.setLyrics(lyrics);
        record.setTitle(title);
        record.setStyle(style);
        record.setMode(mode);
        record.setStatus(STATUS_PENDING);
        musicHistoryMapper.insert(record);

        return response;
    }

    /**
     * 查询音乐生成任务状态。
     *
     * @param taskId MiniMax 任务 ID
     * @return MiniMax API 返回的 JSON 字符串
     */
    public String getMusicStatus(String taskId) {
        return miniMaxClient.getMusicTask(taskId);
    }

    /**
     * 分页查询音乐生成历史记录。
     *
     * @param pageNum  页码（从1开始）
     * @param pageSize 每页条数
     * @return 包含 list 和 total 的 Map
     */
    public Map<String, Object> getMusicHistory(int pageNum, int pageSize) {
        int offset = (pageNum - 1) * pageSize;
        List<MusicHistory> list = musicHistoryMapper.selectList(offset, pageSize);
        long total = musicHistoryMapper.countAll();

        Map<String, Object> result = new HashMap<>();
        result.put("list", list);
        result.put("total", total);
        result.put("page_num", pageNum);
        result.put("page_size", pageSize);
        return result;
    }
}
