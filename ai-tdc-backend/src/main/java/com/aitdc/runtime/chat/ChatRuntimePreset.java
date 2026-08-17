package com.aitdc.runtime.chat;

/**
 * 聊天运行时预设。
 *
 * <p>当前先收敛为一个标准预设，后续可继续扩展受限模式、评测模式等。</p>
 */
public record ChatRuntimePreset(
        String name,
        boolean enableStaticTools,
        boolean enableDynamicTools) {

    public static ChatRuntimePreset standard() {
        return new ChatRuntimePreset("chat-standard", true, true);
    }
}
