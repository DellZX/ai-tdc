package com.aitdc.client;

import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * MiniMax API 客户端，用于调用音乐生成 / 歌词生成接口。
 *
 * <p>MiniMax 相关接口均为<b>同步返回</b>：
 * <ol>
 *   <li>POST /v1/music_generation   创建并直接返回音频（data.audio_url 或 data.audio hex）</li>
 *   <li>POST /v1/lyrics_generation  按描述生成结构化歌词（lyrics 字段，含 14 种结构标签）</li>
 * </ol>
 * 4xx/5xx（如账户权限 410 / 余额不足 402）的错误体也会被原样取回，交由调用方解析 base_resp。</p>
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
     * @param requestBody 包含 model/prompt/lyrics/output_format/audio_setting 等的请求体
     * @return API 返回的 JSON 字符串（成功包含 data.audio_url，业务错误包含 base_resp）
     */
    public String createMusicTask(Object requestBody) {
        return obtainBody(restClient.post()
            .uri("/v1/music_generation")
            .body(requestBody));
    }

    /**
     * 查询音乐生成任务状态（仅当服务端返回异步 task_id 时兜底使用）。
     *
     * @param taskId MiniMax 任务 ID
     * @return API 返回的 JSON 字符串
     */
    public String getMusicTask(String taskId) {
        return obtainBody(restClient.get()
            .uri(uriBuilder -> {
                uriBuilder.path("/v1/music_generation");
                uriBuilder.queryParam("task_id", taskId);
                return uriBuilder.build();
            }));
    }

    /**
     * 生成歌词。
     *
     * <p>mode 支持 write_full_song（写完整歌曲）与 edit（编辑/续写）。</p>
     *
     * @param body 歌词生成的请求体（mode/prompt/lyrics/title）
     * @return API 返回的 JSON 字符串（song_title/style_tags/lyrics/base_resp）
     */
    public String createLyrics(Object body) {
        return obtainBody(restClient.post()
            .uri("/v1/lyrics_generation")
            .body(body));
    }

    /**
     * 翻唱两步流程的<a href="https://platform.minimaxi.com/docs/api-reference/music-cover-preprocess">前处理</a>。
     *
     * <p>传入参考音频 URL，返回 {@code cover_feature_id}（有效期 24 小时，相同音频返回相同 ID），
     * 随后可将其带入 {@link #createMusicTask(Object)} 的 {@code cover_feature_id} 参数生成翻唱版本。</p>
     *
     * @param body 前处理请求体（model/audio_url 或 audio_base64）
     * @return API 返回的 JSON 字符串（data.cover_feature_id / base_resp）
     */
    public String musicCoverPreprocess(Object body) {
        return obtainBody(restClient.post()
            .uri("/v1/music_cover_preprocess")
            .body(body));
    }

    /**
     * 无论成功还是失败都返回服务端响应体（JSON 字符串），交给调用方解析。
     * <p>通过清空默认错误处理，避免 4xx/5xx 直接抛异常丢失错误详情。</p>
     */
    private String obtainBody(RestClient.RequestHeadersSpec<?> spec) {
        return spec.retrieve()
            .onStatus(HttpStatusCode::isError, (request, response) -> {
            })
            .body(String.class);
    }
}