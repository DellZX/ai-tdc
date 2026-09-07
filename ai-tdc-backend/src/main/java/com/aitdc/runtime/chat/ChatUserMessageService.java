package com.aitdc.runtime.chat;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import com.aitdc.rag.RagRetrievalResult;
import com.aitdc.rag.RagService;

/**
 * 统一组装送入模型的用户消息文本。
 *
 * <p>关键变更（对标方案 P1+P2）：
 * <ul>
 *   <li>新增 {@link #prepare(String, List)}：返回 {@link PreparedUserMessage}，
 *       同时携带拼好的文本与 RAG 检索轨迹（含 chunks、距离、错误信息）。
 *       检索轨迹会写入事件流，便于排障和评测。</li>
 *   <li>保留 {@link #buildUserMessage(String, List)} 兼容老调用方，内部委托给 {@link #prepare}。</li>
 *   <li>RAG 检索失败不再吞成空字符串：通过 {@link RagRetrievalResult#getErrorMessage()}
 *       传递给上层，由事件层记录"为什么这次没召回上下文"。</li>
 * </ul>
 */
@Service
@ConditionalOnProperty(name = "ai.tdc.eval.offline", havingValue = "false", matchIfMissing = true)
public class ChatUserMessageService {

    private static final Logger log = LoggerFactory.getLogger(ChatUserMessageService.class);
    private static final int DEFAULT_TOP_K = 4;

    private final RagService ragService;

    public ChatUserMessageService(RagService ragService) {
        this.ragService = ragService;
    }

    /**
     * 组装用户消息：决定要不要走 RAG，并把检索结果一起返回。
     *
     * <p>kbIds 为空 → 不检索，直接返回原文；
     * kbIds 非空 → 检索，命中时把 context 拼到消息前面（带【来源】标识），并返回 chunks 轨迹；
     * 检索失败 → 降级为原文，但 errorMessage 会被带到结果对象里。</p>
     */
    public PreparedUserMessage prepare(String message, List<Long> kbIds) {
        return prepare(message, kbIds, null);
    }

    /**
     * 组装用户消息：决定要不要走 RAG，并把检索结果一起返回。
     *
     * <p>kbIds 为空 → 不检索，直接返回原文；
     * kbIds 非空 → 检索，命中时把 context 拼到消息前面（带【来源】标识），并返回 chunks 轨迹；
     * 检索失败 → 降级为原文，但 errorMessage 会被带到结果对象里。</p>
     *
     * <p>携带 userId 走 {@link RagService#retrieveForUser}，仅检索当前用户可见的
     * public/个人知识库，避免越权读取他人私有知识库。</p>
     */
    public PreparedUserMessage prepare(String message, List<Long> kbIds, Integer userId) {
        if (kbIds == null || kbIds.isEmpty()) {
            return new PreparedUserMessage(message, RagRetrievalResult.empty());
        }
        RagRetrievalResult retrieval = ragService.retrieveForUser(message, DEFAULT_TOP_K, kbIds, userId);
        if (retrieval.getErrorMessage() != null) {
            log.warn("[ChatUserMessage] RAG 检索失败,降级为无上下文: {}", retrieval.getErrorMessage());
            return new PreparedUserMessage(message, retrieval);
        }
        if (!retrieval.hasContext()) {
            return new PreparedUserMessage(message, retrieval);
        }
        String augmented = "请基于以下参考资料回答问题，优先引用参考文档中的内容；"
            + "如参考资料不足再结合你的知识回答，并在涉及具体来源时标注文件名。\n\n"
            + "【参考资料】\n" + retrieval.getContext()
            + "\n\n【问题】" + message;
        return new PreparedUserMessage(augmented, retrieval);
    }

    /** 兼容老调用方：只返回拼好的文本 */
    public String buildUserMessage(String message, List<Long> kbIds) {
        return prepare(message, kbIds).content();
    }
}
