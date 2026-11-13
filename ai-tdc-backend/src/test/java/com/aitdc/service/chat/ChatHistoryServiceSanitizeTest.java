package com.aitdc.service.chat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import com.aitdc.mapper.ChatHistoryMapper;
import com.aitdc.model.ChatHistory;
import com.aitdc.model.ChatHistoryContent;
import com.aitdc.model.ContentSegment;
import com.aitdc.model.ToolCallRecord;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

/**
 * 历史落库控制字符兜底清洗测试集（2026-10-20 事故回归）：
 * 工具二进制混入 toolCalls 时 PG jsonb 拒绝 \u0000 导致整轮回复落库失败，
 * 落库前统一清洗后任何脏数据都不再阻断历史保存。
 *
 * @author ai-tdc
 * @date 2026-10-20
 */
class ChatHistoryServiceSanitizeTest {

    private final ChatHistoryMapper mapper = Mockito.mock(ChatHistoryMapper.class);
    private final ChatHistoryService service = new ChatHistoryService(
            mapper, Mockito.mock(com.aitdc.service.document.ChatAttachmentService.class));

    private ToolCallRecord buildRecord() {
        ToolCallRecord record = new ToolCallRecord();
        record.setName("tdc_export");
        record.setArgs("{\"plat_id\":0}");
        record.setResult("\"result\":\"PK\u0003\u0004\u0014\u0000...\"");
        record.setFullResult("full\u0000binary");
        return record;
    }

    @Test
    @DisplayName("toolCalls 中的 NUL/控制字符在落库前被清洗（事故主场景）")
    void shouldSanitizeToolCallsBeforeInsert() {
        ToolCallRecord record = buildRecord();

        service.saveAssistantMessage("s1", 1, "回复文本", List.of(record), "qwen3.8-flash",
            100, "{\"latency_ms\":577}", null, null);

        ArgumentCaptor<ChatHistory> captor = ArgumentCaptor.forClass(ChatHistory.class);
        verify(mapper).insert(captor.capture());
        ChatHistory inserted = captor.getValue();
        assertThat(inserted.getContent().getText()).isEqualTo("回复文本");
        assertThat(record.getResult()).doesNotContain("\u0000").doesNotContain("\u0003");
        assertThat(record.getFullResult()).doesNotContain("\u0000");
        // toolCalls JSON 串同样干净
        assertThat(inserted.getToolCalls()).doesNotContain("\\u0000");
    }

    @Test
    @DisplayName("时间线段落（text + 段内 toolCalls）同步清洗")
    void shouldSanitizeSegments() {
        ToolCallRecord record = buildRecord();
        ContentSegment toolSegment = new ContentSegment("tools");
        toolSegment.setToolCalls(List.of(record));
        ContentSegment textSegment = new ContentSegment("text");
        textSegment.setText("正文\u0000脏字符");

        service.saveAssistantMessage("s1", 1, "回复", List.of(record), null,
            null, null, List.of(toolSegment, textSegment), null);

        assertThat(textSegment.getText()).isEqualTo("正文脏字符");
        assertThat(record.getResult()).doesNotContain("\u0000");
    }

    @Test
    @DisplayName("null 的可选字段（segments/digest/metadata）不抛 NPE")
    void shouldTolerateNullOptionalFields() {
        service.saveAssistantMessage("s1", 1, "纯文本回复", null, null, null, null, null, null);

        ArgumentCaptor<ChatHistory> captor = ArgumentCaptor.forClass(ChatHistory.class);
        verify(mapper).insert(captor.capture());
        ChatHistoryContent content = captor.getValue().getContent();
        assertThat(content.getText()).isEqualTo("纯文本回复");
        assertThat(content.getToolCalls()).isNull();
        assertThat(content.getSegments()).isNull();
    }
}
