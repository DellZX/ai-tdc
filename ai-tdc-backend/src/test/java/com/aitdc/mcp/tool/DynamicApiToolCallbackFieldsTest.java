package com.aitdc.mcp.tool;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import com.aitdc.client.TdcApiClient;
import com.aitdc.dto.ToolApiResponse;
import com.aitdc.dto.ToolRegistryEntry;
import com.aitdc.model.HttpMethod;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 动态工具 fields 字段裁剪测试集（2026-10-20 事故回归）：
 * 明细列表类接口全字段 JSON 超字符预算被静默截断，模型拿半截数据算错排名。
 * fields 通用参数让模型按需声明所需字段，工具层对返回列表元素做投影，
 * 同样预算容量提升数倍；截断时 wrapper 侧另附 available_fields 引导重试。
 *
 * @author ai-tdc
 * @date 2026-10-20
 */
class DynamicApiToolCallbackFieldsTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private TdcApiClient client;

    @BeforeEach
    void setUp() {
        client = Mockito.mock(TdcApiClient.class);
    }

    private ToolRegistryEntry buildEntry() {
        ToolRegistryEntry entry = new ToolRegistryEntry();
        entry.setApiId(901);
        entry.setToolName("tdc_get_center_data_backend_track_mkt_kpi_old_query_prog");
        entry.setDescription("查询营销老歌KPI完成度");
        entry.setHttpMethod("GET");
        entry.setPath("/center-data/backend/track-mkt-kpi/old/query-prog");
        return entry;
    }

    private DynamicApiToolCallback buildCallback() {
        return new DynamicApiToolCallback(buildEntry(), HttpMethod.GET, client, List.of());
    }

    /** center-data 主流响应：data.total + data.list（每条多字段）+ data.stat 汇总 */
    private static final String FULL_RESPONSE = """
        {"code":0,"msg":"","data":{"total":2,"useDate":"2026-10-19",
        "list":[
          {"track_name":"幻痛药","dept_id":2,"curr_est_rev":1556454.73,"first_mkt_date":"2026-06-02","tsid":"T1"},
          {"track_name":"一样的月光","dept_id":0,"curr_est_rev":1345822.60,"first_mkt_date":"2026-01-15","tsid":"T2"}
        ],
        "stat":{"total_rev":2902277.33,"track_cnt":2}}}""";

    @Test
    @DisplayName("顶层 fields：列表元素仅保留声明字段，total/stat 汇总结构不受影响")
    void shouldProjectFieldsFromTopLevel() throws Exception {
        Mockito.when(client.exchangeForTool(Mockito.eq(HttpMethod.GET), Mockito.anyString(),
                Mockito.anyMap(), Mockito.isNull()))
            .thenReturn(ToolApiResponse.ofText(FULL_RESPONSE));

        String result = buildCallback().call(
            "{\"params\":{\"plat_id\":0},\"fields\":[\"track_name\",\"curr_est_rev\"]}");

        JsonNode node = MAPPER.readTree(result);
        JsonNode list = node.path("data").path("list");
        assertThat(list.size()).isEqualTo(2);
        for (JsonNode item : list) {
            assertThat(item.size()).isEqualTo(2);
            assertThat(item.has("track_name")).isTrue();
            assertThat(item.has("curr_est_rev")).isTrue();
            assertThat(item.has("tsid")).isFalse();
            assertThat(item.has("dept_id")).isFalse();
        }
        // 非列表结构原样保留：total/useDate/stat 汇总不丢
        assertThat(node.path("data").path("total").asInt()).isEqualTo(2);
        assertThat(node.path("data").path("stat").path("total_rev").asDouble()).isEqualTo(2902277.33);
    }

    @Test
    @DisplayName("params 内 fields（call_tool 模式）：同样投影，且 fields 不透传给下游接口")
    void shouldProjectFieldsFromParamsAndStripFromQuery() throws Exception {
        Mockito.when(client.exchangeForTool(Mockito.eq(HttpMethod.GET), Mockito.anyString(),
                Mockito.anyMap(), Mockito.isNull()))
            .thenReturn(ToolApiResponse.ofText(FULL_RESPONSE));

        String result = buildCallback().call(
            "{\"params\":{\"plat_id\":0,\"fields\":[\"track_name\"]}}");

        JsonNode node = MAPPER.readTree(result);
        assertThat(node.path("data").path("list").get(0).size()).isEqualTo(1);
        assertThat(node.path("data").path("list").get(0).has("track_name")).isTrue();

        // fields 是工具层通用参数，必须从下游 query 中剔除
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> queryCaptor = ArgumentCaptor.forClass(Map.class);
        Mockito.verify(client).exchangeForTool(Mockito.eq(HttpMethod.GET), Mockito.anyString(),
            queryCaptor.capture(), Mockito.isNull());
        assertThat(queryCaptor.getValue()).doesNotContainKey("fields");
        assertThat(queryCaptor.getValue()).containsEntry("plat_id", "0");
    }

    @Test
    @DisplayName("fields 兼容逗号分隔字符串传法")
    void shouldSupportCommaSeparatedFields() throws Exception {
        Mockito.when(client.exchangeForTool(Mockito.eq(HttpMethod.GET), Mockito.anyString(),
                Mockito.anyMap(), Mockito.isNull()))
            .thenReturn(ToolApiResponse.ofText(FULL_RESPONSE));

        String result = buildCallback().call(
            "{\"params\":{\"plat_id\":0,\"fields\":\"track_name,curr_est_rev\"}}");

        JsonNode node = MAPPER.readTree(result);
        JsonNode first = node.path("data").path("list").get(0);
        assertThat(first.size()).isEqualTo(2);
        assertThat(first.has("track_name")).isTrue();
        assertThat(first.has("curr_est_rev")).isTrue();
    }

    @Test
    @DisplayName("未传 fields：响应原样返回不投影")
    void shouldNotProjectWhenFieldsAbsent() throws Exception {
        Mockito.when(client.exchangeForTool(Mockito.eq(HttpMethod.GET), Mockito.anyString(),
                Mockito.anyMap(), Mockito.isNull()))
            .thenReturn(ToolApiResponse.ofText(FULL_RESPONSE));

        String result = buildCallback().call("{\"params\":{\"plat_id\":0}}");

        JsonNode node = MAPPER.readTree(result);
        assertThat(node.path("data").path("list").get(0).size()).isEqualTo(5);
    }

    @Test
    @DisplayName("非 JSON 响应 + fields：原样返回，投影不破坏调用链")
    void shouldGracefullySkipProjectionForNonJson() throws Exception {
        Mockito.when(client.exchangeForTool(Mockito.eq(HttpMethod.GET), Mockito.anyString(),
                Mockito.anyMap(), Mockito.isNull()))
            .thenReturn(ToolApiResponse.ofText("plain text response"));

        String result = buildCallback().call(
            "{\"params\":{},\"fields\":[\"track_name\"]}");

        assertThat(result).isEqualTo("plain text response");
    }

    @Test
    @DisplayName("input schema 声明 fields 参数，模型可发现该通用能力")
    void shouldExposeFieldsInInputSchema() throws Exception {
        String schema = buildCallback().getToolDefinition().inputSchema();

        JsonNode node = MAPPER.readTree(schema);
        JsonNode fieldsProp = node.path("properties").path("fields");
        assertThat(fieldsProp.path("type").asText()).isEqualTo("array");
        assertThat(fieldsProp.path("description").asText()).contains("字段裁剪");
    }
}
