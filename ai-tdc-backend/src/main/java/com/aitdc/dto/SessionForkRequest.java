package com.aitdc.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 会话 fork 请求：从已有会话分叉出新会话，保留前 N 轮历史。
 *
 * <p>使用场景：
 * <ul>
 *   <li>假设性追问：用户想从某次对话分叉，探索不同方向</li>
 *   <li>对比实验：同一上下文下跑不同 preset/工具，看输出差异</li>
 *   <li>回滚重试：发现当前方向跑偏了，回到 N 轮前重新开始</li>
 * </ul>
 *
 * @param sourceSessionId 源会话 id（必填）
 * @param keepCount       保留的最新 N 条历史消息数（默认 10，范围 1-100）
 * @param targetSessionId 目标会话 id（可选，为空时后端生成 UUID）
 */
public record SessionForkRequest(
        @NotBlank(message = "sourceSessionId 不能为空")
        @Size(max = 100, message = "sourceSessionId 长度不能超过100")
        String sourceSessionId,

        @Min(value = 1, message = "keepCount 最小为 1")
        @Max(value = 100, message = "keepCount 最大为 100")
        Integer keepCount,

        @Size(max = 100, message = "targetSessionId 长度不能超过100")
        String targetSessionId
) {
}
