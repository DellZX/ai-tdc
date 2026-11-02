package com.aitdc.mcp.tool;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import com.aitdc.client.TdcApiClient;
import com.aitdc.context.AuthContextHolder;
import com.aitdc.context.ChatContextHolder;
import com.aitdc.dto.ToolApiResponse;
import com.aitdc.dto.ToolRegistryEntry;
import com.aitdc.model.ChatAttachment;
import com.aitdc.model.HttpMethod;
import com.aitdc.service.document.ChatAttachmentService;
import com.aitdc.service.document.DocumentRenderService;
import com.aitdc.service.mcp.ToolRegistryStore;
import com.aitdc.service.permission.BackendOperationService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * exportData 服务端导出工具单测（2026-10-27 事故 session 12ad3134 回归）：
 * 该事故中模型分页拉 200 行进上下文再手拼 Excel rows，数据过两遍模型上下文
 * 撞 5 万字符截断预算。本工具改为服务端分页拉全量直出附件，明细不过模型。
 *
 * <p>覆盖：多页拉取至末页停止、maxRows 裁齐标记截断、fields 白名单、
 * fail-closed 权限校验、未注册接口拒绝、业务错误码、空数据、
 * preview 单元格裁剪、分页参数剥离、结果 JSON 下载字段排序。</p>
 *
 * @author ai-tdc
 * @date 2026-10-27
 */
class DataExportToolsTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String PATH = "/backend/dashi-track/infringing/monitor/list";

    private TdcApiClient tdcApiClient;
    private ToolRegistryStore toolRegistryStore;
    private BackendOperationService backendOperationService;
    private DocumentRenderService renderService;
    private ChatAttachmentService attachmentService;
    private DataExportTools tools;
    private ToolRegistryEntry entry;

    @BeforeEach
    void setUp() throws java.io.IOException {
        tdcApiClient = mock(TdcApiClient.class);
        toolRegistryStore = mock(ToolRegistryStore.class);
        backendOperationService = mock(BackendOperationService.class);
        renderService = mock(DocumentRenderService.class);
        attachmentService = mock(ChatAttachmentService.class);
        tools = new DataExportTools(tdcApiClient, toolRegistryStore, backendOperationService,
            renderService, attachmentService);

        // 注册中心启用条目：GET 列表接口，带权限标识
        entry = new ToolRegistryEntry();
        entry.setPath(PATH);
        entry.setHttpMethod("GET");
        entry.setOperationNames("dashi:track:query");
        // 标准分页协议描述：pullAllRows 按 param_desc 探测 PageStyle，缺失会被判 NONE 只拉单页
        entry.setParamDesc(java.util.Map.of("page_num", "页码", "page_size", "每页条数"));
        when(toolRegistryStore.listEnabled()).thenReturn(List.of(entry));
        // 用户 authorities 与条目 operation_names 有交集 → 放行
        when(backendOperationService.queryAuthorityNamesByUserId(1001))
            .thenReturn(Set.of("dashi:track:query"));
        when(renderService.renderXlsx(Mockito.anyList())).thenReturn(new byte[]{1, 2, 3});

        ChatAttachment attachment = new ChatAttachment();
        attachment.setId(9527L);
        attachment.setFileName("监控TOP.xlsx");
        attachment.setFileType("xlsx");
        when(attachmentService.saveAttachment(Mockito.anyString(), Mockito.eq("xlsx"),
            Mockito.any(), Mockito.eq("sess-1"), Mockito.eq("turn-1"), Mockito.eq(1001L),
            Mockito.eq(ChatAttachmentService.SOURCE_AI_GENERATED)))
            .thenReturn(attachment);

        // 工具线程内静态上下文：权限校验与附件归属依赖
        AuthContextHolder.setUserId(1001);
        ChatContextHolder.setSessionId("sess-1");
        ChatContextHolder.setTurnId("turn-1");
    }

    @AfterEach
    void tearDown() {
        AuthContextHolder.clear();
        ChatContextHolder.clear();
    }

    /** 生成 center-data 主流列表响应：total 总数，list 内 count 行（行号从 from 起） */
    private String listResponse(int total, int from, int count) {
        StringBuilder sb = new StringBuilder("{\"code\":200,\"msg\":\"\",\"data\":{\"total\":")
            .append(total).append(",\"list\":[");
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append("{\"song_name\":\"歌曲").append(from + i).append("\",\"plat_id\":86}");
        }
        sb.append("]}}");
        return sb.toString();
    }

    /** 分页 mock：按 page_num 返回对应页；firstQuery 捕获第一页请求参数供断言 */
    private AtomicReference<Map<String, String>> mockPagedFetch(int total) {
        AtomicReference<Map<String, String>> firstQuery = new AtomicReference<>();
        when(tdcApiClient.exchangeForTool(Mockito.eq(HttpMethod.GET), Mockito.eq(PATH),
            Mockito.anyMap(), Mockito.isNull())).thenAnswer(inv -> {
                Map<String, String> query = inv.getArgument(2);
                firstQuery.compareAndSet(null, query);
                int pageNum = Integer.parseInt(query.get("page_num"));
                int count = Math.max(0, Math.min(500, total - (pageNum - 1) * 500));
                return ToolApiResponse.ofText(listResponse(total, (pageNum - 1) * 500, count));
            });
        return firstQuery;
    }

    @Test
    @DisplayName("多页拉全量：1120 行分 3 页至末页停止，结果 JSON 下载字段排最前")
    void shouldPullAllPagesAndExposeDownloadFieldsFirst() throws Exception {
        mockPagedFetch(1120);

        String result = tools.exportData("监控TOP", PATH, null, null, null, null);

        JsonNode node = MAPPER.readTree(result);
        // 1120 行 / 每页 500 = 3 页：末页 120 行 < 500 即停
        verify(tdcApiClient, Mockito.times(3)).exchangeForTool(Mockito.eq(HttpMethod.GET),
            Mockito.eq(PATH), Mockito.anyMap(), Mockito.isNull());
        assertThat(node.path("row_count").asInt()).isEqualTo(1120);
        assertThat(node.path("data_total").asInt()).isEqualTo(1120);
        assertThat(node.path("truncated").asBoolean()).isFalse();
        // 前四个字段必须是下载字段：结果被截到 200 字符摘要时前端文档卡片仍可解析
        Iterator<String> fieldNames = node.fieldNames();
        assertThat(fieldNames.next()).isEqualTo("attachment_id");
        assertThat(fieldNames.next()).isEqualTo("file_name");
        assertThat(fieldNames.next()).isEqualTo("file_type");
        assertThat(fieldNames.next()).isEqualTo("download_url");
        assertThat(node.path("download_url").asText())
            .isEqualTo("/ai-tdc/chat/attachments/9527/download");
        // 附件入库须带当前会话/轮次/用户上下文
        verify(attachmentService).saveAttachment(Mockito.eq("监控TOP"), Mockito.eq("xlsx"),
            Mockito.any(), Mockito.eq("sess-1"), Mockito.eq("turn-1"), Mockito.eq(1001L),
            Mockito.eq(ChatAttachmentService.SOURCE_AI_GENERATED));
    }

    @Test
    @DisplayName("行数上限：maxRows=800 时拉 2 页（1000 行）裁齐 800 并标记 truncated")
    void shouldTrimRowsToMaxRowsAndMarkTruncated() throws Exception {
        mockPagedFetch(2000);

        String result = tools.exportData("导出", PATH, null, null, null, 800);

        JsonNode node = MAPPER.readTree(result);
        // 第 1 页 500 行 < 800 继续拉，第 2 页累计 1000 行 >= 800 停止
        verify(tdcApiClient, Mockito.times(2)).exchangeForTool(Mockito.eq(HttpMethod.GET),
            Mockito.eq(PATH), Mockito.anyMap(), Mockito.isNull());
        // 整页粒度超出部分裁齐
        assertThat(node.path("row_count").asInt()).isEqualTo(800);
        assertThat(node.path("data_total").asInt()).isEqualTo(2000);
        assertThat(node.path("truncated").asBoolean()).isTrue();
        assertThat(node.path("message").asText()).contains("截断");
    }

    @Test
    @DisplayName("fields 白名单：columns 仅含白名单字段，preview 按列取值")
    void shouldRestrictColumnsByFieldsWhitelist() throws Exception {
        when(tdcApiClient.exchangeForTool(Mockito.eq(HttpMethod.GET), Mockito.eq(PATH),
            Mockito.anyMap(), Mockito.isNull()))
            .thenReturn(ToolApiResponse.ofText(listResponse(2, 0, 2)));

        String result = tools.exportData("导出", PATH, null, "[\"song_name\"]", null, null);

        JsonNode node = MAPPER.readTree(result);
        assertThat(node.path("columns").toString()).isEqualTo("[\"song_name\"]");
        assertThat(node.path("preview").size()).isEqualTo(2);
        assertThat(node.path("preview").get(0).size()).isEqualTo(1);
        assertThat(node.path("preview").get(0).get(0).asText()).isEqualTo("歌曲0");
    }

    @Test
    @DisplayName("权限 fail-closed：authorities 与 operation_names 无交集时拒绝导出，不渲染 Excel")
    void shouldRejectWhenUserLacksPermission() throws Exception {
        when(backendOperationService.queryAuthorityNamesByUserId(1001))
            .thenReturn(Set.of("other:perm"));

        String result = tools.exportData("导出", PATH, null, null, null, null);

        JsonNode node = MAPPER.readTree(result);
        assertThat(node.path("error_code").asText()).isEqualTo("export_data_failed");
        assertThat(node.path("error_message").asText()).contains("权限");
        verify(renderService, never()).renderXlsx(Mockito.anyList());
        verify(attachmentService, never()).saveAttachment(Mockito.anyString(),
            Mockito.anyString(), Mockito.any(), Mockito.anyString(), Mockito.anyString(),
            Mockito.anyLong(), Mockito.anyString());
    }

    @Test
    @DisplayName("用户上下文缺失：无法识别当前用户时 fail-closed 拒绝")
    void shouldRejectWhenUserIdMissing() throws Exception {
        AuthContextHolder.clear();

        String result = tools.exportData("导出", PATH, null, null, null, null);

        JsonNode node = MAPPER.readTree(result);
        assertThat(node.path("error_code").asText()).isEqualTo("export_data_failed");
        assertThat(node.path("error_message").asText()).contains("无法识别当前用户");
        verify(tdcApiClient, never()).exchangeForTool(Mockito.any(), Mockito.anyString(),
            Mockito.any(), Mockito.any());
    }

    @Test
    @DisplayName("接口未注册：listEnabled 无匹配路径时拒绝并提示")
    void shouldRejectWhenPathNotRegistered() throws Exception {
        when(toolRegistryStore.listEnabled()).thenReturn(List.of());

        String result = tools.exportData("导出", "/backend/not/exist/list", null, null, null, null);

        JsonNode node = MAPPER.readTree(result);
        assertThat(node.path("error_code").asText()).isEqualTo("export_data_failed");
        assertThat(node.path("error_message").asText()).contains("未注册");
        verify(tdcApiClient, never()).exchangeForTool(Mockito.any(), Mockito.anyString(),
            Mockito.any(), Mockito.any());
    }

    @Test
    @DisplayName("业务错误码：接口返回 code!=200 时透出业务错误，不生成附件")
    void shouldSurfaceBusinessErrorWhenCodeNotSuccess() throws Exception {
        when(tdcApiClient.exchangeForTool(Mockito.eq(HttpMethod.GET), Mockito.eq(PATH),
            Mockito.anyMap(), Mockito.isNull()))
            .thenReturn(ToolApiResponse.ofText("{\"code\":500,\"msg\":\"sys error\",\"data\":null}"));

        String result = tools.exportData("导出", PATH, null, null, null, null);

        JsonNode node = MAPPER.readTree(result);
        assertThat(node.path("error_code").asText()).isEqualTo("export_data_failed");
        assertThat(node.path("error_message").asText()).contains("code=500").contains("sys error");
        verify(renderService, never()).renderXlsx(Mockito.anyList());
    }

    @Test
    @DisplayName("空数据：查询成功但无数据行时返回错误且不生成附件")
    void shouldReturnErrorWhenNoRows() throws Exception {
        when(tdcApiClient.exchangeForTool(Mockito.eq(HttpMethod.GET), Mockito.eq(PATH),
            Mockito.anyMap(), Mockito.isNull()))
            .thenReturn(ToolApiResponse.ofText(listResponse(0, 0, 0)));

        String result = tools.exportData("导出", PATH, null, null, null, null);

        JsonNode node = MAPPER.readTree(result);
        assertThat(node.path("error_code").asText()).isEqualTo("export_data_failed");
        assertThat(node.path("error_message").asText()).contains("没有数据行");
        verify(renderService, never()).renderXlsx(Mockito.anyList());
    }

    @Test
    @DisplayName("preview 裁剪：超过 60 字符的单元格截断并以省略号结尾")
    void shouldClipPreviewCellBeyondLimit() throws Exception {
        // 100 字符长值：preview 单元格须裁剪
        String longValue = "长".repeat(100);
        when(tdcApiClient.exchangeForTool(Mockito.eq(HttpMethod.GET), Mockito.eq(PATH),
            Mockito.anyMap(), Mockito.isNull()))
            .thenReturn(ToolApiResponse.ofText(
                "{\"code\":200,\"msg\":\"\",\"data\":{\"total\":1,\"list\":[{\"song_name\":\"" + longValue + "\"}]}}"));

        String result = tools.exportData("导出", PATH, null, null, null, null);

        JsonNode node = MAPPER.readTree(result);
        String cell = node.path("preview").get(0).get(0).asText();
        assertThat(cell.length()).isEqualTo(61);
        assertThat(cell).endsWith("…");
    }

    @Test
    @DisplayName("分页参数剥离：params 里误传的 page_num/page_size/fields 不透传，分页由工具统一控制")
    void shouldStripPagingParamsFromUserParams() throws Exception {
        AtomicReference<Map<String, String>> firstQuery = mockPagedFetch(1);

        tools.exportData("导出", PATH,
            "{\"plat_id\":86,\"page_num\":3,\"page_size\":50,\"fields\":\"song_name\"}", null, null, null);

        Map<String, String> query = firstQuery.get();
        // 分页由本工具从第 1 页、每页 500 起步；fields 是误传键，直接剥离
        assertThat(query.get("page_num")).isEqualTo("1");
        assertThat(query.get("page_size")).isEqualTo("500");
        assertThat(query).doesNotContainKey("fields");
        assertThat(query.get("plat_id")).isEqualTo("86");
    }
}
