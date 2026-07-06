package com.aitdc.controller.music;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * AI 音乐生成请求体。
 *
 * @param prompt     音乐描述提示词
 * @param lyrics     自定义歌词（mode=custom 时必填）
 * @param title      歌曲标题
 * @param style      音乐风格（如 pop, rock, electronic）
 * @param mode       生成模式：custom（自定义歌词）或 auto（AI 生成歌词）
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
public record MusicGenerateRequest(
    @NotBlank(message = "提示词不能为空")
    @Size(max = 500, message = "提示词不超过500字符")
    String prompt,

    @Size(max = 2000, message = "歌词不超过2000字符")
    String lyrics,

    @Size(max = 100, message = "标题不超过100字符")
    String title,

    @Size(max = 50, message = "风格不超过50字符")
    String style,

    @Size(max = 20, message = "模式不超过20字符")
    String mode
) {}
