package com.aitdc.mcp.tool;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import com.aitdc.client.TdcApiClient;
import com.aitdc.dto.ToolApiResponse;
import com.aitdc.dto.ToolRegistryEntry;
import com.aitdc.model.HttpMethod;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 动态工具参数传递冒烟测试：数组/对象参数不再被 asText() 静默碾平。
 *
 * <p>背景（2026-10-13 事故）：call 阶段所有参数统一 {@code asText()} 拍平，
 * JSON 数组 {@code [112]} 被碾成空串，{@code sp_id_arr} 渠道过滤凭空丢失
 * （同一接口传 "112" 得 105,312 条、传 [112] 得 284,812 条全渠道数据）。
 * 修复后：query 数组拍成逗号分隔，POST/PUT body 保留 JSON 结构。</p>
 *
 * <p>2026-10-20 起统一走 {@code exchangeForTool}（content-type 分流文本/文件流），
 * mock 断言同步切换。</p>
 *
 * @author ai-tdc
 * @date 2026-10-13
 */
class DynamicApiToolCallbackParamFlattenTest {

    private ToolRegistryEntry buildEntry(HttpMethod method, String path) {
        ToolRegistryEntry entry = new ToolRegistryEntry();
        entry.setApiId(701);
        entry.setToolName("tdc_test_param_flatten");
        entry.setDescription("参数拍平行为测试");
        entry.setHttpMethod(method.name());
        entry.setPath(path);
        return entry;
    }

    @Test
    @DisplayName("GET：数组参数拍成逗号分隔字符串，单元素 [112] 等价 \"112\"")
    void shouldFlattenSingleElementArrayQueryParam() {
        TdcApiClient client = Mockito.mock(TdcApiClient.class);
        Mockito.when(client.exchangeForTool(Mockito.eq(HttpMethod.GET), Mockito.anyString(),
                Mockito.anyMap(), Mockito.isNull()))
            .thenReturn(ToolApiResponse.ofText("{}"));
        DynamicApiToolCallback callback = new DynamicApiToolCallback(
            buildEntry(HttpMethod.GET, "/backend/dmh-track-data/songs-list"),
            HttpMethod.GET, client, List.of());

        callback.call("{\"params\":{\"sp_id_arr\":[112]}}");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> captor =
            ArgumentCaptor.forClass((Class<Map<String, String>>) (Class<?>) Map.class);
        Mockito.verify(client).exchangeForTool(Mockito.eq(HttpMethod.GET), Mockito.anyString(),
            captor.capture(), Mockito.isNull());
        assertThat(captor.getValue()).containsEntry("sp_id_arr", "112");
    }

    @Test
    @DisplayName("GET：多元素数组拍成 \"112,113\"，空数组与 null 直接跳过不占 query")
    void shouldSkipEmptyArrayAndNullQueryParams() {
        TdcApiClient client = Mockito.mock(TdcApiClient.class);
        Mockito.when(client.exchangeForTool(Mockito.eq(HttpMethod.GET), Mockito.anyString(),
                Mockito.anyMap(), Mockito.isNull()))
            .thenReturn(ToolApiResponse.ofText("{}"));
        DynamicApiToolCallback callback = new DynamicApiToolCallback(
            buildEntry(HttpMethod.GET, "/backend/dmh-track-data/songs-list"),
            HttpMethod.GET, client, List.of());

        callback.call("{\"params\":{\"sp_id_arr\":[112,113],\"empty_arr\":[],\"keyword\":null,\"plat_id\":86}}");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> captor =
            ArgumentCaptor.forClass((Class<Map<String, String>>) (Class<?>) Map.class);
        Mockito.verify(client).exchangeForTool(Mockito.eq(HttpMethod.GET), Mockito.anyString(),
            captor.capture(), Mockito.isNull());
        Map<String, String> query = captor.getValue();
        assertThat(query).containsEntry("sp_id_arr", "112,113");
        assertThat(query).containsEntry("plat_id", "86");
        assertThat(query).doesNotContainKey("empty_arr");
        assertThat(query).doesNotContainKey("keyword");
    }

    @Test
    @DisplayName("POST：body 保留 JSON 结构，数组字段原样传 List 而非被碾成字符串")
    void shouldPreserveArrayInPostBody() {
        TdcApiClient client = Mockito.mock(TdcApiClient.class);
        Mockito.when(client.exchangeForTool(Mockito.eq(HttpMethod.POST), Mockito.anyString(),
                Mockito.isNull(), Mockito.any()))
            .thenReturn(ToolApiResponse.ofText("{}"));
        DynamicApiToolCallback callback = new DynamicApiToolCallback(
            buildEntry(HttpMethod.POST, "/backend/track-mkt-kpi/edit-by-asset-id"),
            HttpMethod.POST, client, List.of());

        callback.call("{\"params\":{\"asset_id\":\"abc\",\"plat_track_arr\":[{\"plat_id\":6,\"track_id\":1}]}}");

        ArgumentCaptor<Object> bodyCaptor = ArgumentCaptor.forClass(Object.class);
        Mockito.verify(client).exchangeForTool(Mockito.eq(HttpMethod.POST), Mockito.anyString(),
            Mockito.isNull(), bodyCaptor.capture());
        assertThat(bodyCaptor.getValue()).isInstanceOf(Map.class);
        Object arrayValue = ((Map<?, ?>) bodyCaptor.getValue()).get("plat_track_arr");
        assertThat(arrayValue).isInstanceOf(List.class);
        assertThat((List<?>) arrayValue).hasSize(1);
    }

    @Test
    @DisplayName("GET：标量数值按文本传递（86 → \"86\"），与既有口径一致")
    void shouldPassScalarAsText() {
        TdcApiClient client = Mockito.mock(TdcApiClient.class);
        Mockito.when(client.exchangeForTool(Mockito.eq(HttpMethod.GET), Mockito.anyString(),
                Mockito.anyMap(), Mockito.isNull()))
            .thenReturn(ToolApiResponse.ofText("{}"));
        DynamicApiToolCallback callback = new DynamicApiToolCallback(
            buildEntry(HttpMethod.GET, "/backend/song/detail"),
            HttpMethod.GET, client, List.of());

        callback.call("{\"params\":{\"plat_id\":86}}");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> captor =
            ArgumentCaptor.forClass((Class<Map<String, String>>) (Class<?>) Map.class);
        Mockito.verify(client).exchangeForTool(Mockito.eq(HttpMethod.GET), Mockito.anyString(),
            captor.capture(), Mockito.isNull());
        assertThat(captor.getValue()).containsEntry("plat_id", "86");
    }
}
