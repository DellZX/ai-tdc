package com.aitdc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 翻唱前处理请求体。
 *
 * <p>对应 MiniMax music-cover-preprocess 接口：传入参考音频的 URL，
 * 返回 {@code cover_feature_id}，可用于后续生成该音频的翻唱版本。</p>
 *
 * @param audioUrl 参考音频的可访问 URL（时长 6 秒~6 分钟、最大 50MB、常见音频格式）
 *
 * @author ai-tdc
 * @date 2026-09-04
 */
public record CoverRequest(
    @NotBlank(message = "参考音频 URL 不能为空")
    @Size(max = 2048, message = "参考音频 URL 不超过2048字符")
    String audioUrl
) {}