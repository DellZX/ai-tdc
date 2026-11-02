package com.aitdc.mcp.tool;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import com.aitdc.client.TdcApiClient;
import com.aitdc.context.AuthContextHolder;
import com.aitdc.context.ChatContextHolder;
import com.aitdc.dto.ToolApiResponse;
import com.aitdc.dto.ToolRegistryEntry;
import com.aitdc.model.ChatAttachment;
import com.aitdc.model.HttpMethod;
import com.aitdc.service.document.ChatAttachmentService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 动态工具文件流响应处理测试集（2026-10-20 事故回归）：
 * export 类接口返回 xlsx 字节流（PK 头含 \u0000），此前按 String 塞进工具结果
 * 导致 chat_history（jsonb）落库失败、整轮 AI 回复丢失。
 * 修复后：文件流上传 FastDFS 保存为会话附件，回传 attachment_id/download_url。
 *
 * @author ai-tdc
 * @date 2026-10-20
 */
class DynamicApiToolCallbackFileResponseTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final byte[] XLSX_BYTES = {0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x00, 0x00};

    private TdcApiClient client;
    private ChatAttachmentService attachmentService;

    @BeforeEach
    void setUp() {
        client = Mockito.mock(TdcApiClient.class);
        attachmentService = Mockito.mock(ChatAttachmentService.class);
        // 模拟工具执行线程的会话上下文（wrapper 真实链路中由 populateAuthContext 写入）
        ChatContextHolder.setSessionId("session-test");
        ChatContextHolder.setTurnId("turn-test");
        AuthContextHolder.setUserId(42);
    }

    private ToolRegistryEntry buildEntry() {
        ToolRegistryEntry entry = new ToolRegistryEntry();
        entry.setApiId(900);
        entry.setToolName("tdc_get_center_data_backend_track_mkt_kpi_old_export_data");
        entry.setDescription("导出营销老歌KPI数据");
        entry.setHttpMethod("GET");
        entry.setPath("/center-data/backend/track-mkt-kpi/old/export-data");
        return entry;
    }

    @Test
    @DisplayName("文件流响应：xlsx 字节上传附件服务，回传 attachment_id/download_url 且不含二进制")
    void shouldSaveFileResponseAsAttachment() throws Exception {
        Mockito.when(client.exchangeForTool(Mockito.eq(HttpMethod.GET), Mockito.anyString(),
                Mockito.anyMap(), Mockito.isNull()))
            .thenReturn(ToolApiResponse.ofFile(XLSX_BYTES,
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "导出数据.xlsx"));
        ChatAttachment saved = new ChatAttachment();
        saved.setId(666L);
        // 生产链路 saveAttachment 会把入参 fileType/fileName 落到返回对象，mock 对齐该契约
        saved.setFileType("xlsx");
        Mockito.when(attachmentService.saveAttachment(Mockito.anyString(), Mockito.anyString(),
                Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(),
                Mockito.eq(ChatAttachmentService.SOURCE_AI_GENERATED)))
            .thenReturn(saved);

        DynamicApiToolCallback callback = new DynamicApiToolCallback(
            buildEntry(), HttpMethod.GET, client, List.of(), java.util.Map.of(), attachmentService);
        String result = callback.call("{\"params\":{\"plat_id\":0}}");

        JsonNode node = MAPPER.readTree(result);
        assertThat(node.path("attachment_id").asLong()).isEqualTo(666L);
        assertThat(node.path("file_type").asText()).isEqualTo("xlsx");
        assertThat(node.path("download_url").asText())
            .isEqualTo("/ai-tdc/chat/attachments/666/download");
        assertThat(node.path("file_size").asInt()).isEqualTo(XLSX_BYTES.length);
        // 原始字节绝不能出现在工具结果里
        assertThat(result).doesNotContain("PK");

        // 上传的是原始字节，文件名/归属上下文正确
        ArgumentCaptor<byte[]> bytesCaptor = ArgumentCaptor.forClass(byte[].class);
        Mockito.verify(attachmentService).saveAttachment(Mockito.eq("导出数据.xlsx"),
            Mockito.eq("xlsx"), bytesCaptor.capture(), Mockito.eq("session-test"),
            Mockito.eq("turn-test"), Mockito.eq(42L),
            Mockito.eq(ChatAttachmentService.SOURCE_AI_GENERATED));
        assertThat(bytesCaptor.getValue()).isEqualTo(XLSX_BYTES);
    }

    @Test
    @DisplayName("Content-Disposition 缺失：client 兜底名（路径尾段+时间戳）无扩展名时按 content-type 补 .xlsx")
    void shouldFallbackFileNameWhenDispositionMissing() throws Exception {
        // 生产链路：Content-Disposition 缺失时 TdcApiClient 兜底命名 "路径尾段_时间戳"（无扩展名）
        Mockito.when(client.exchangeForTool(Mockito.eq(HttpMethod.GET), Mockito.anyString(),
                Mockito.anyMap(), Mockito.isNull()))
            .thenReturn(ToolApiResponse.ofFile(XLSX_BYTES,
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "export-data_1760947200000"));
        ChatAttachment saved = new ChatAttachment();
        saved.setId(1L);
        Mockito.when(attachmentService.saveAttachment(Mockito.anyString(), Mockito.anyString(),
                Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(),
                Mockito.eq(ChatAttachmentService.SOURCE_AI_GENERATED)))
            .thenReturn(saved);

        DynamicApiToolCallback callback = new DynamicApiToolCallback(
            buildEntry(), HttpMethod.GET, client, List.of(), java.util.Map.of(), attachmentService);
        callback.call("{\"params\":{}}");

        ArgumentCaptor<String> nameCaptor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(attachmentService).saveAttachment(nameCaptor.capture(),
            Mockito.eq("xlsx"), Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(),
            Mockito.eq(ChatAttachmentService.SOURCE_AI_GENERATED));
        assertThat(nameCaptor.getValue()).startsWith("export-data_").endsWith(".xlsx");
    }

    @Test
    @DisplayName("附件服务不可用：返回结构化错误 JSON，不抛异常中断调用链")
    void shouldReturnErrorJsonWhenAttachmentServiceMissing() {
        Mockito.when(client.exchangeForTool(Mockito.eq(HttpMethod.GET), Mockito.anyString(),
                Mockito.anyMap(), Mockito.isNull()))
            .thenReturn(ToolApiResponse.ofFile(XLSX_BYTES, "application/octet-stream", null));

        DynamicApiToolCallback callback = new DynamicApiToolCallback(
            buildEntry(), HttpMethod.GET, client, List.of());
        String result = callback.call("{\"params\":{}}");

        assertThat(result).contains("error").contains("附件服务不可用");
    }

    @Test
    @DisplayName("超过 20MB 上限的文件：不上传，返回错误提示")
    void shouldRejectOversizedFile() {
        byte[] huge = new byte[21 * 1024 * 1024];
        Mockito.when(client.exchangeForTool(Mockito.eq(HttpMethod.GET), Mockito.anyString(),
                Mockito.anyMap(), Mockito.isNull()))
            .thenReturn(ToolApiResponse.ofFile(huge, "application/octet-stream", null));

        DynamicApiToolCallback callback = new DynamicApiToolCallback(
            buildEntry(), HttpMethod.GET, client, List.of(), java.util.Map.of(), attachmentService);
        String result = callback.call("{\"params\":{}}");

        assertThat(result).contains("20MB");
        Mockito.verifyNoInteractions(attachmentService);
    }

    @Test
    @DisplayName("JSON 文本响应走原链路，控制字符被兜底清洗")
    void shouldSanitizeTextResponse() {
        Mockito.when(client.exchangeForTool(Mockito.eq(HttpMethod.GET), Mockito.anyString(),
                Mockito.anyMap(), Mockito.isNull()))
            .thenReturn(ToolApiResponse.ofText("{\"total\":105312,\"note\":\"bad\u0000char\"}"));

        DynamicApiToolCallback callback = new DynamicApiToolCallback(
            buildEntry(), HttpMethod.GET, client, List.of());
        String result = callback.call("{\"params\":{}}");

        assertThat(result).isEqualTo("{\"total\":105312,\"note\":\"badchar\"}");
    }
}
