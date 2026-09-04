package com.aitdc.client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * fal.ai MiniMax Music 客户端（托管版，OpenAI 兼容，异步队列）。
 *
 * <p>MiniMax 官方音乐接口自 2026-08-20 起不对新用户开放（410/2153），
 * 通用路径为使用 fal.ai 托管的 MiniMax-Music 模型。fal 采用<b>异步队列</b>：
 * <ol>
 *   <li>POST /fal-ai/minimax-music/v2.6             提交任务，返回 request_id</li>
 *   <li>GET  /fal-ai/minimax-music/v2.6/requests/{id}/status  轮询状态</li>
 *   <li>GET  /fal-ai/minimax-music/v2.6/requests/{id}          取结果（audio.url 直链）</li>
 * </ol>
 * 鉴权用 {@code Authorization: Key <fal-api-key>}。余额不足等服务端错误体原样返回，交由调用方解析。</p>
 *
 * @author ai-tdc
 * @date 2026-09-04
 */
@Component
public class FalMusicClient {

    /** fal 音乐队列基础地址 */
    private static final String QUEUE_BASE = "https://queue.fal.run";
    /** 托管的 MiniMax Music 模型端点 */
    private static final String MUSIC_ENDPOINT = "/fal-ai/minimax-music/v2.6";

    private final RestClient restClient;

    public FalMusicClient(@Value("${minimax.fal-api-key:placeholder}") String falApiKey) {
        this.restClient = RestClient.builder()
            .baseUrl(QUEUE_BASE)
            .defaultHeader("Authorization", "Key " + falApiKey)
            .defaultHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
            .build();
    }

    /**
     * 提交一次音乐生成任务。
     *
     * @param requestBody fal MinimaxMusicV26Input（prompt/lyrics/lyrics_optimizer/audio_setting 等）
     * @return 队列返回的 JSON 字符串（含 request_id；余额不足为 detail 错误体）
     */
    public String submit(Object requestBody) {
        return obtainBody(restClient.post()
            .uri(MUSIC_ENDPOINT)
            .body(requestBody));
    }

    /**
     * 查询任务状态。
     *
     * @param taskId fal 返回的 request_id
     * @return JSON 字符串（status 为 IN_QUEUE / IN_PROGRESS / COMPLETED，失败为 detail）
     */
    public String status(String taskId) {
        return obtainBody(restClient.get()
            .uri("/fal-ai/minimax-music/v2.6/requests/{id}/status", taskId));
    }

    /**
     * 取任务结果。
     *
     * @param taskId fal 返回的 request_id
     * @return JSON 字符串（成功含 audio.url）
     */
    public String result(String taskId) {
        return obtainBody(restClient.get()
            .uri("/fal-ai/minimax-music/v2.6/requests/{id}", taskId));
    }

    /** 无论成功失败都返回响应体 JSON 字符串，交给调用方解析，避免 4xx/5xx 丢失错误详情 */
    private String obtainBody(RestClient.RequestHeadersSpec<?> spec) {
        return spec.retrieve()
            .onStatus(HttpStatusCode::isError, (request, response) -> {
            })
            .body(String.class);
    }
}