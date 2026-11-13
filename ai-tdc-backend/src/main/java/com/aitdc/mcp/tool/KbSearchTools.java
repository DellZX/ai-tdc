package com.aitdc.mcp.tool;

import java.util.List;

import com.aitdc.context.AuthContextHolder;
import com.aitdc.model.Kb;
import com.aitdc.rag.RagRetrievalResult;
import com.aitdc.rag.RagService;
import com.aitdc.service.chat.AttachmentContextService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/**
 * 大文档检索工具集：检索用户上传的超限大文档（已解析入「对话文件解析库」）。
 *
 * <p>附件上下文只注入入库说明，模型回答文档相关问题前用本工具按关键词
 * 检索原文片段，避免把全文烧进上下文。KB 为懒建的私有库，按用户隔离。</p>
 *
 * @author ai-tdc
 * @date 2026-10-30
 */
@Component
public class KbSearchTools {

    /** 检索召回条数：分块足够回答单点问题，过多会挤占上下文 */
    private static final int SEARCH_TOP_K = 5;

    private final RagService ragService;

    public KbSearchTools(RagService ragService) {
        this.ragService = ragService;
    }

    @Tool(description = "检索用户上传的超限大文档（已自动解析入库「对话文件解析库」）。"
            + "当附件上下文提示某文档已入库时，回答该文档相关问题前必须先用本工具按关键词检索原文片段。"
            + "检索纪律（必须遵守）：单轮回答最多检索 3 次（更换 2-3 组不同关键词即可）；"
            + "已有命中片段足够回答就立即停止检索并作答；3 次后仍未命中相关内容，"
            + "基于已获取的片段如实说明文档未涉及该主题，禁止继续无限重试。")
    public String searchKbDocs(
            @ToolParam(description = "检索关键词/问题，如「违约责任条款」「项目验收标准」") String query) {
        Integer userId = AuthContextHolder.getUserId();
        if (userId == null) {
            return "（无法识别当前用户，检索失败）";
        }
        Long kbId = findAttachmentKbId(userId);
        if (kbId == null) {
            return "（当前用户尚未上传任何大文档入库）";
        }
        RagRetrievalResult result = ragService.retrieveForUser(query, SEARCH_TOP_K, List.of(kbId), userId);
        if (result.hasContext()) {
            return "【检索命中片段】\n" + result.getContext();
        }
        return result.getErrorMessage() != null
                ? "（检索失败：" + result.getErrorMessage() + "）"
                : "（未检索到相关内容，请换关键词重试）";
    }

    /** 定位当前用户的附件解析库（按名称+私有 scope+归属过滤），不存在返回 null */
    private Long findAttachmentKbId(Integer userId) {
        String kbName = AttachmentContextService.ATTACHMENT_KB_NAME;
        for (Kb kb : ragService.listAvailableKbs(userId)) {
            if (kbName.equals(kb.getName())
                    && "private".equals(kb.getScope())
                    && kb.getOwnerId() != null && kb.getOwnerId().equals(userId)) {
                return kb.getId();
            }
        }
        return null;
    }
}
