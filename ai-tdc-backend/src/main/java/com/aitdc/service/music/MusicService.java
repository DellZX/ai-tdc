package com.aitdc.service.music;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.aitdc.client.FalMusicClient;
import com.aitdc.client.MiniMaxClient;
import com.aitdc.dto.MusicGenerateResult;
import com.aitdc.mapper.MusicHistoryMapper;
import com.aitdc.model.MusicHistory;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * AI 音乐生成服务，封装 MiniMax API 调用与历史记录管理。
 *
 * <p>官方音乐生成接口为<b>同步返回</b>：POST /v1/music_generation 一次请求即返回音频直链
 * （data.audio_url）。为兼容历史异步形态，解析时同时识别 task_id 做兜底。</p>
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Service
public class MusicService {

    private static final Logger log = LoggerFactory.getLogger(MusicService.class);

    private static final String STATUS_PENDING = "pending";
    private static final String STATUS_SUCCESS = "success";
    /** 默认音乐模型：音乐接口 8/20 起仅存量付费用户可用，模型版本以账户实际支持为准，可经配置覆盖 */
    private static final String DEFAULT_MUSIC_MODEL = "music-2.7";
    /** 默认音乐提供方：官方已对新用户停服，默认走 fal.ai 托管版 */
    private static final String DEFAULT_MUSIC_PROVIDER = "fal";
    /** 提供方：fal.ai 托管 MiniMax-Music */
    private static final String PROVIDER_FAL = "fal";
    /** 提供方：MiniMax 官方接口（仅历史付费用户可用） */
    private static final String PROVIDER_MINIMAX = "minimax";
    /** 翻唱前处理专用模型 */
    private static final String COVER_MODEL = "music-cover";
    /** MiniMax 业务成功状态码 */
    private static final int CODE_OK = 0;
    /** 音乐 API 不再对新用户开放（仅存量付费老用户可用） */
    private static final int CODE_MUSIC_UNAVAILABLE = 2153;
    /** 歌曲名/风格标签等文本字段深度，避免缺失时误读为"0"等错误值，统一用空串兜底 */
    private static final String EMPTY = "";

    private final MiniMaxClient miniMaxClient;
    private final FalMusicClient falMusicClient;
    private final MusicHistoryMapper musicHistoryMapper;
    private final String musicModel;
    private final String musicProvider;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public MusicService(MiniMaxClient miniMaxClient,
                        FalMusicClient falMusicClient,
                        MusicHistoryMapper musicHistoryMapper,
                        @Value("${minimax.music-model:" + DEFAULT_MUSIC_MODEL + "}") String musicModel,
                        @Value("${minimax.music-provider:" + DEFAULT_MUSIC_PROVIDER + "}") String musicProvider) {
        this.miniMaxClient = miniMaxClient;
        this.falMusicClient = falMusicClient;
        this.musicHistoryMapper = musicHistoryMapper;
        this.musicModel = musicModel;
        this.musicProvider = musicProvider;
    }

    /**
     * 生成音乐。
     *
     * @param prompt 音乐描述提示词
     * @param lyrics 歌词（可为空，为空时服务端据 prompt 自动生成）
     * @param title  歌曲标题（可选）
     * @param style  音乐风格（可选，融入 prompt 语义）
     * @param mode   生成模式：custom（自定义歌词）/ auto（自动写词）
     * @return 结构化结果：同步返回音频 URL，失败返回 status=error 与友好提示
     */
    public MusicGenerateResult generateMusic(String prompt, String lyrics, String title, String style, String mode) {
        if (PROVIDER_FAL.equals(musicProvider)) {
            return generateViaFal(prompt, lyrics, title, style, mode);
        }
        return generateViaMinimax(prompt, lyrics, title, style, mode);
    }

    /** fal.ai 托管版生成：提交异步任务，返回 request_id 供轮询 */
    private MusicGenerateResult generateViaFal(String prompt, String lyrics, String title, String style, String mode) {
        Map<String, Object> body = buildFalGenerateBody(prompt, lyrics, style, mode);
        String response = safeCall(() -> falMusicClient.submit(body));

        JsonNode root = asJson(response);
        // fal 服务端业务错误统一在 detail 字段（如账户余额锁定、参数非法等）
        String detail = root.path("detail").asText(EMPTY);
        if (!detail.isBlank()) {
            return MusicGenerateResult.error(friendlyFalError(detail));
        }
        String taskId = root.path("request_id").asText(EMPTY);
        if (taskId.isBlank()) {
            return MusicGenerateResult.error("未获取到 fal 任务 ID：".concat(root.toString()));
        }
        saveHistory(prompt, lyrics, title, style, mode, taskId, STATUS_PENDING, null);
        return MusicGenerateResult.async(taskId);
    }

    /** MiniMax 官方版生成（保留，仅供历史付费账户直连） */
    private MusicGenerateResult generateViaMinimax(String prompt, String lyrics, String title, String style, String mode) {
        String requestBody = buildGenerateBody(prompt, lyrics, title, style, mode);
        String response = safeCall(() -> miniMaxClient.createMusicTask(requestBody));

        JsonNode root = asJson(response);
        int code = root.path("base_resp").path("status_code").asInt(-1);

        // 业务失败：把 code 映射为友好提示（2153 为账户权限类）
        if (code != CODE_OK) {
            String msg = root.path("base_resp").path("status_msg").asText("音乐生成失败");
            return MusicGenerateResult.error(friendlyError(code, msg));
        }

        // 同步：data.audio_url 直接拿到音频直链
        JsonNode data = root.path("data");
        String audioUrl = data.path("audio_url").asText(EMPTY);
        String songName = data.path("song_name").asText(EMPTY);
        if (!audioUrl.isBlank()) {
            saveHistory(prompt, lyrics, title, style, mode, null, STATUS_SUCCESS, audioUrl);
            return MusicGenerateResult.sync(audioUrl, songName);
        }

        // 兜底：异步任务形态
        String taskId = root.path("task_id").asText(EMPTY);
        if (!taskId.isBlank()) {
            saveHistory(prompt, lyrics, title, style, mode, taskId, STATUS_PENDING, null);
            return MusicGenerateResult.async(taskId);
        }

        return MusicGenerateResult.error("未从响应中解析出音频地址：".concat(root.toString()));
    }

    /**
     * 使用 MiniMax 歌词生成接口按描述创作完整歌词。
     *
     * @param prompt 歌曲主题/风格描述
     * @param title  歌曲标题（可选，传后保持标题）
     * @return 生成的歌词正文（含结构标签）
     */
    public String generateLyrics(String prompt, String title) {
        Map<String, Object> body = new HashMap<>();
        body.put("mode", "write_full_song");
        body.put("prompt", prompt);
        if (title != null && !title.isBlank()) {
            body.put("title", title);
        }

        String response = safeCall(() -> miniMaxClient.createLyrics(body));
        JsonNode root = asJson(response);
        int code = root.path("base_resp").path("status_code").asInt(-1);
        if (code != CODE_OK) {
            String msg = root.path("base_resp").path("status_msg").asText("歌词生成失败");
            throw new IllegalStateException(friendlyError(code, msg));
        }
        return root.path("lyrics").asText(EMPTY);
    }

    /**
     * 翻唱前处理：把参考音频转成可复用的翻唱特征。
     *
     * <p>对应官方 two-step 翻唱流程的第一步。<a href="https://platform.minimaxi.com/docs/api-reference/music-cover-preprocess">文档</a>
     * 要求参考音频时长 6 秒~6 分钟、最大 50MB，且为 mp3/wav/flac 等常见格式。</p>
     *
     * @param audioUrl 参考音频的可访问 URL
     * @return 翻唱特征 ID（cover_feature_id），可用于音乐生成接口生成翻唱版本
     */
    public String coverPreprocess(String audioUrl) {
        Map<String, Object> body = new HashMap<>();
        body.put("model", COVER_MODEL);
        body.put("audio_url", audioUrl);

        String response = safeCall(() -> miniMaxClient.musicCoverPreprocess(body));
        JsonNode root = asJson(response);
        int code = root.path("base_resp").path("status_code").asInt(-1);
        if (code != CODE_OK) {
            String msg = root.path("base_resp").path("status_msg").asText("翻唱预处理失败");
            throw new IllegalStateException(friendlyError(code, msg));
        }
        return root.path("data").path("cover_feature_id").asText(EMPTY);
    }

    /**
     * 查询音乐生成任务状态（异步形态）。
     *
     * @param taskId 任务 ID（fal 为 request_id，MiniMax 为 task_id）
     * @return 与上层解析兼容的 JSON 字符串（status=pending/failed/success，成功含 data.audio_url）
     */
    public String getMusicStatus(String taskId) {
        if (PROVIDER_FAL.equals(musicProvider)) {
            return pollFalStatus(taskId);
        }
        return miniMaxClient.getMusicTask(taskId);
    }

    /** fal.ai 轮询：按队列状态映射为上层可解析的 JSON（COMPLETED 时额外取回音频直链） */
    private String pollFalStatus(String taskId) {
        String statusResp = safeCall(() -> falMusicClient.status(taskId));
        JsonNode statusRoot = asJson(statusResp);
        String status = statusRoot.path("status").asText(EMPTY);
        if (!"COMPLETED".equals(status)) {
            // IN_QUEUE / IN_PROGRESS 继续等待；detail 说明失败
            String detail = statusRoot.path("detail").asText(EMPTY);
            if (!detail.isBlank()) {
                return "{\"status\":\"failed\"}";
            }
            return "{\"status\":\"pending\"}";
        }
        String resultResp = safeCall(() -> falMusicClient.result(taskId));
        JsonNode resultRoot = asJson(resultResp);
        String audioUrl = resultRoot.path("audio").path("url").asText(EMPTY);
        if (audioUrl.isBlank()) {
            return "{\"status\":\"failed\"}";
        }
        return "{\"status\":\"success\",\"data\":{\"audio_url\":\"" + audioUrl + "\"}}";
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

    /** 组装 fal.ai 音乐生成请求体（异步队列，返回 Map 由 RestClient 序列化） */
    private Map<String, Object> buildFalGenerateBody(String prompt, String lyrics, String style, String mode) {
        String promptText = joinPrompt(prompt, style);
        // fal 要求 prompt 长度 10~2000，过短时补足描述，避免参数校验失败
        if (promptText.length() < 10) {
            promptText = promptText + "，创作一首歌曲";
        }

        Map<String, Object> body = new HashMap<>();
        body.put("prompt", promptText);
        body.put("is_instrumental", false);
        // 传入歌词则按歌词直出（保证歌与展示歌词一致）；否则由服务端根据 prompt 自动写词
        if (lyrics != null && !lyrics.isBlank()) {
            body.put("lyrics", lyrics);
            body.put("lyrics_optimizer", false);
        } else {
            body.put("lyrics_optimizer", true);
        }

        Map<String, Object> audioSetting = new HashMap<>();
        audioSetting.put("sample_rate", 44100);
        audioSetting.put("bitrate", 256000);
        audioSetting.put("format", "mp3");
        body.put("audio_setting", audioSetting);
        return body;
    }

    /** 组装音乐生成请求体（同步优先 + 音频直链 + 自动写词兜底） */
    private String buildGenerateBody(String prompt, String lyrics, String title, String style, String mode) {
        boolean isCustom = "custom".equals(mode);
        String promptText = joinPrompt(prompt, style);

        Map<String, Object> body = new HashMap<>();
        body.put("model", musicModel);
        body.put("prompt", promptText);
        // 自定义歌词时带出；否则留空，交由服务端 lyrics_optimizer 自动创作
        if (isCustom && lyrics != null && !lyrics.isBlank()) {
            body.put("lyrics", lyrics);
        }
        body.put("output_format", "url");
        body.put("lyrics_optimizer", !isCustom);
        body.put("is_instrumental", false);

        Map<String, Object> audioSetting = new HashMap<>();
        audioSetting.put("sample_rate", 44100);
        audioSetting.put("bitrate", 256000);
        audioSetting.put("format", "mp3");
        body.put("audio_setting", audioSetting);

        if (title != null && !title.isBlank()) {
            body.put("title", title);
        }
        try {
            return objectMapper.writeValueAsString(body);
        } catch (Exception e) {
            throw new IllegalStateException("组装音乐请求失败", e);
        }
    }

    /** prompt 与 style 合并进描述，增强风格表达 */
    private String joinPrompt(String prompt, String style) {
        if (style == null || style.isBlank()) {
            return prompt;
        }
        return prompt.trim().endsWith(",") ? prompt + style : prompt + "," + style;
    }

    /** 统一兜底：把网络/异常转换为业务错误结果，避免把堆栈抛给前端 */
    private String safeCall(Callable<String> supplier) {
        try {
            return supplier.call();
        } catch (Exception e) {
            log.warn("MiniMax 音乐接口调用失败: {}", e.getMessage());
            return buildErrorBody(e.getMessage());
        }
    }

    /** 非 JSON 异常包装成标准 base_resp 结构，便于统一友好化 */
    private String buildErrorBody(String msg) {
        String safe = msg == null ? "未知错误" : msg.replace("\"", "'");
        return "{\"base_resp\":{\"status_code\":-1,\"status_msg\":\"" + safe + "\"},\"data\":{}}";
    }

    /** 状态码 → 对用户可读的提示 */
    private String friendlyError(int code, String raw) {
        if (code == CODE_MUSIC_UNAVAILABLE) {
            return "MiniMax 音乐/歌词接口（2026-08-20 起）仅对存量付费老用户开放，当前 API Key 被判定为新用户无权调用。"
                + "仅账户充值余额不足以开通，请在 platform.minimaxi.com「账户管理>接口密钥」确认该 Key 所属账户为 8/20 前的付费用户，"
                + "或更换一个已达标的 Key 后再重试。原错误：" + raw;
        }
        return raw;
    }

    /** fal.ai 业务错误 → 对用户可读的提示（余额不足、参数非法等） */
    private String friendlyFalError(String detail) {
        if (detail != null && detail.toLowerCase().contains("balance")) {
            return "fal.ai 账户余额不足或已锁定，请到 https://fal.ai/dashboard 充值后重试。错误详情：" + detail;
        }
        return "fal.ai 音乐生成失败：" + (detail == null ? "未知错误" : detail);
    }

    /** 容错解析响应为 JsonNode，失败返回空对象 */
    private JsonNode asJson(String response) {
        try {
            if (response == null || response.isBlank()) {
                return objectMapper.createObjectNode();
            }
            return objectMapper.readTree(response);
        } catch (Exception e) {
            log.warn("解析 MiniMax 响应失败: {}", e.getMessage());
            return objectMapper.createObjectNode();
        }
    }

    /** 写历史记录：同步保存音频 URL，异步仅保存 task_id */
    private void saveHistory(String prompt, String lyrics, String title, String style,
                             String mode, String taskId, String status, String audioUrl) {
        try {
            MusicHistory record = new MusicHistory();
            record.setPrompt(prompt);
            record.setLyrics(lyrics);
            record.setTitle(title);
            record.setStyle(style);
            record.setMode(mode);
            record.setTaskId(taskId);
            record.setAudioUrl(audioUrl);
            record.setStatus(status);
            musicHistoryMapper.insert(record);
        } catch (Exception e) {
            // 历史记录失败不影响主流程
            log.warn("保存音乐历史记录失败: {}", e.getMessage());
        }
    }

    /** 可抛异常的调用封装 */
    @FunctionalInterface
    private interface Callable<T> {
        T call() throws Exception;
    }
}