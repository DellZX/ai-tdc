package com.aitdc.runtime.chat;

import com.aitdc.rag.RagRetrievalResult;

/**
 * 送入模型前已经组装好的用户消息。
 */
public record PreparedUserMessage(
        String content,
        RagRetrievalResult retrievalResult) {
}
