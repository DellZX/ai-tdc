package com.aitdc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 卡片网格位置更新请求 DTO（前端拖拽回存）。
 *
 * @param positionJson 网格位置 JSON：{x,y,w,h}
 */
public record WidgetPositionRequest(
        @NotBlank(message = "positionJson不能为空")
        @Size(max = 500, message = "positionJson长度不能超过500")
        String positionJson) {
}
