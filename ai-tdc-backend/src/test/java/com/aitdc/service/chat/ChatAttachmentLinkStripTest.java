package com.aitdc.service.chat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.aitdc.service.chat.ChatApplicationService.AttachmentLinkStreamSanitizer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 附件下载裸链接剥除逻辑单元测试。
 *
 * <p>背景（2026-10-28 事故）：模型在回复正文输出 markdown 下载链接
 * {@code [文件名](/ai-tdc/chat/attachments/114/download)}，用户点击后是浏览器原生跳转
 * 不带 Authorization 头，AttachmentController 鉴权失败返回 401。修复策略：
 * 下载入口一律由前端附件卡片提供，正文中的裸链接在流中（SSE）与落库两个环节剥成纯文本文件名。</p>
 *
 * @author ai-tdc
 * @date 2026-10-28
 */
class ChatAttachmentLinkStripTest {

    // ======================== 落库环节：全量替换 ========================

    @Test
    @DisplayName("落库剥除：markdown 附件链接替换为纯文本文件名")
    void stripReplacesAttachmentLinkWithText() {
        String in = "明细已导出：[太合曲库QQ音乐上榜歌曲_20261017-20261027.xlsx]"
            + "(/ai-tdc/chat/attachments/114/download)，共 69 行。";
        assertEquals("明细已导出：太合曲库QQ音乐上榜歌曲_20261017-20261027.xlsx，共 69 行。",
            ChatHistoryService.stripAttachmentLinks(in));
    }

    @Test
    @DisplayName("落库剥除：多条附件链接全部替换")
    void stripReplacesMultipleLinks() {
        String in = "[a.xlsx](/ai-tdc/chat/attachments/1/download) 与 [b.docx](/ai-tdc/chat/attachments/2/download)";
        assertEquals("a.xlsx 与 b.docx", ChatHistoryService.stripAttachmentLinks(in));
    }

    @Test
    @DisplayName("落库剥除：普通外链与普通方括号文本不受影响")
    void stripKeepsNormalLinksAndBrackets() {
        String normal = "参考 [官网](https://taihe.com) 与数组 [1,2,3] 的说明。";
        assertEquals(normal, ChatHistoryService.stripAttachmentLinks(normal));
    }

    @Test
    @DisplayName("落库剥除：无链接或空文本原样返回")
    void stripKeepsPlainText() {
        assertEquals("普通回答", ChatHistoryService.stripAttachmentLinks("普通回答"));
        assertEquals("", ChatHistoryService.stripAttachmentLinks(""));
        assertNull(ChatHistoryService.stripAttachmentLinks(null));
    }

    // ======================== 流中环节：跨 chunk 缓冲剥除 ========================

    @Test
    @DisplayName("流中剥除：链接跨 chunk 到达时在闭合帧整体替换")
    void sanitizerHandlesLinkAcrossChunks() {
        AttachmentLinkStreamSanitizer sanitizer = new AttachmentLinkStreamSanitizer();
        StringBuilder emitted = new StringBuilder();
        emitted.append(sanitizer.offer("明细已导出：[太合曲库.xlsx](/ai-tdc/chat/att"));
        // 第一帧处于链接中间态：只允许"明细已导出："下发，"[太合..."缓冲
        assertEquals("明细已导出：", emitted.toString());
        emitted.append(sanitizer.offer("achments/114/download) 完成。"));
        // 第二帧链接闭合：缓冲内容整体替换为文件名后下发
        assertEquals("明细已导出：太合曲库.xlsx 完成。", emitted.toString());
        // 流尾无残留
        assertEquals("", sanitizer.flush());
    }

    @Test
    @DisplayName("流中透传：普通链接跨 chunk 原样下发不误伤")
    void sanitizerPassesThroughNormalLink() {
        AttachmentLinkStreamSanitizer sanitizer = new AttachmentLinkStreamSanitizer();
        StringBuilder emitted = new StringBuilder();
        emitted.append(sanitizer.offer("参考 [官网](https://tai"));
        emitted.append(sanitizer.offer("he.com) 说明。"));
        assertEquals("参考 [官网](https://taihe.com) 说明。", emitted.toString());
    }

    @Test
    @DisplayName("流中透传：普通方括号文本不被卡住")
    void sanitizerPassesThroughBrackets() {
        AttachmentLinkStreamSanitizer sanitizer = new AttachmentLinkStreamSanitizer();
        StringBuilder emitted = new StringBuilder();
        emitted.append(sanitizer.offer("区间 [10-17, 10-27] 内"));
        assertEquals("区间 [10-17, 10-27] 内", emitted.toString());
    }

    @Test
    @DisplayName("流中放行：孤立左括号遇换行立即原样放行，不卡尾部内容")
    void sanitizerReleasesOnNewline() {
        AttachmentLinkStreamSanitizer sanitizer = new AttachmentLinkStreamSanitizer();
        StringBuilder emitted = new StringBuilder();
        // 第一帧：'[' 前安全文本立即下发，'[' 起缓冲
        emitted.append(sanitizer.offer("数组 ["));
        assertEquals("数组 ", emitted.toString());
        // 第二帧：缓冲遇换行原样放行
        emitted.append(sanitizer.offer("下标\n后续"));
        assertEquals("数组 [下标\n后续", emitted.toString());
    }

    @Test
    @DisplayName("流中冲洗：流尾残缺的链接中间态经 flush 原样下发（渲染为普通文本不可点击）")
    void sanitizerFlushReleasesIncompleteTail() {
        AttachmentLinkStreamSanitizer sanitizer = new AttachmentLinkStreamSanitizer();
        // '导出为 ' 已在 offer 时下发，缓冲区只剩链接中间态
        sanitizer.offer("导出为 [残缺.xlsx](/ai-tdc/chat/att");
        String flushed = sanitizer.flush();
        assertEquals("[残缺.xlsx](/ai-tdc/chat/att", flushed);
    }

    @Test
    @DisplayName("流中剥除：单帧完整闭合的附件链接在 offer 时即替换，flush 无残留")
    void sanitizerReplacesLinkClosedInSingleChunk() {
        AttachmentLinkStreamSanitizer sanitizer = new AttachmentLinkStreamSanitizer();
        assertEquals("导出为 完整.xlsx",
            sanitizer.offer("导出为 [完整.xlsx](/ai-tdc/chat/attachments/9/download)"));
        assertEquals("", sanitizer.flush());
    }
}
