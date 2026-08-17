package com.aitdc.runtime.chat;

import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import com.aitdc.rag.RagService;

/**
 * 统一组装用户实际送进模型的问题文本。
 */
@Service
@ConditionalOnProperty(name = "ai.tdc.eval.offline", havingValue = "false", matchIfMissing = true)
public class ChatUserMessageService {

    private final RagService ragService;

    public ChatUserMessageService(RagService ragService) {
        this.ragService = ragService;
    }

    public String buildUserMessage(String message, List<Long> kbIds) {
        if (kbIds == null || kbIds.isEmpty()) {
            return message;
        }
        String ragContext = ragService.retrieveContext(message, 4, kbIds);
        if (ragContext == null || ragContext.isBlank()) {
            return message;
        }
        return "【参考资料】\n" + ragContext + "\n\n【问题】" + message;
    }
}
