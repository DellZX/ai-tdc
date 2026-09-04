package com.aitdc.client;

import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * MiniMax API 客户端，用于调用音乐生成接口。
 *
 * <p>MiniMax 音乐生成 API 流程：
 * <ol>
 *   <li>POST /v1/music_generation 创建生成任务</li>
 *   <li>GET /v1/music_generation?task_id=xxx 查询任务状态和音频 URL</li>
 * </ol>
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Component
public class MiniMaxClient {

    private final RestClient restClient;

    public MiniMaxClient(@Value("${minimax.base-url:https://api.minimaxi.com}") String baseUrl,
                         @Value("${minimax.api-key:placeholder}") String apiKey) {
        this.restClient = RestClient.builder()
            .baseUrl(baseUrl)
            .defaultHeader("Authorization", "Bearer " + apiKey)
            .defaultHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
            .build();
    }

    /**
     * 创建音乐生成任务。
     *
     * @param requestBody 包含 prompt/lyrics/title/style/mode 的请求体
     * @return MiniMax API 返回的 JSON 字符串，包含 task_id
     */
    public String createMusicTask(Object requestBody) {
        return restClient.post()
            .uri("/v1/music_generation")
            .body(requestBody)
            .retrieve()
            .body(String.class);
    }

    /**
     * 查询音乐生成任务状态。
     *
     * @param taskId MiniMax 任务 ID
     * @return MiniMax API 返回的 JSON 字符串，包含 status 和 audio_url
     */
    public String getMusicTask(String taskId) {
        return restClient.get()
            .uri(uriBuilder -> {
                uriBuilder.path("/v1/music_generation");
                uriBuilder.queryParam("task_id", taskId);
                return uriBuilder.build();
            })
            .retrieve()
            .body(String.class);
    }

    /**
     * 查询音乐生成任务状态（Map 参数版本）。
     *
     * @param params 查询参数
     * @return API 返回的 JSON 字符串
     */
    public String getMusicTask(Map<String, String> params) {
        return restClient.get()
            .uri(uriBuilder -> {
                uriBuilder.path("/v1/music_generation");
                if (params != null) {
                    params.forEach(uriBuilder::queryParam);
                }
                return uriBuilder.build();
            })
            .retrieve()
            .body(String.class);
    }
}
