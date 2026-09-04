package com.aitdc.dto;

/**
 * MiniMax 音乐生成结果（同步音频 或 异步任务）。
 *
 * @param taskId   异步任务 ID（服务端返回 task_id 时填充，用于兜底轮询）
 * @param audioUrl 音频直链 URL（同步返回时填充，有效期 24 小时）
 * @param songName 歌曲名（异步任务完成后才有）
 * @param status   结果形态：sync / async / error
 * @param message  提示或错误消息
 *
 * @author ai-tdc
 * @date 2026-09-04
 */
public record MusicGenerateResult(
        String taskId,
        String audioUrl,
        String songName,
        String status,
        String message) {

    public static MusicGenerateResult sync(String audioUrl, String songName) {
        return new MusicGenerateResult(null, audioUrl, songName, "sync", null);
    }

    public static MusicGenerateResult async(String taskId) {
        return new MusicGenerateResult(taskId, null, null, "async", null);
    }

    public static MusicGenerateResult error(String message) {
        return new MusicGenerateResult(null, null, null, "error", message);
    }
}