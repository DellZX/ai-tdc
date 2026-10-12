package com.aitdc.mcp.tool;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import com.aitdc.client.TdcApiClient;
import com.aitdc.dto.ApiParamMetadata;
import com.aitdc.dto.ToolRegistryEntry;
import com.aitdc.model.HttpMethod;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 动态工具参数说明下放（search_tools 附 params_schema）冒烟测试。
 *
 * <p>背景（2026-10-12 会话 0a64a13d 事故）：动态工具检索结果不带任何参数信息，
 * 模型只能凭语义猜参数名（artist_id 写成 artist_name、platform_id 传成名称）。
 * 修复后 search_tools 结果必须携带 param_desc（人工优先）+ 反射元数据补位的
 * 扁平参数说明。</p>
 *
 * @author ai-tdc
 * @date 2026-10-12
 */
class DynamicApiToolParamGuideTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ToolRegistryEntry buildSocialFeedEntry() {
        ToolRegistryEntry entry = new ToolRegistryEntry();
        entry.setApiId(702);
        entry.setToolName("tdc_get_center_data_backend_artist_manager_detail_social_feed");
        entry.setDescription("查询指定艺人在某个社交平台上的社交内容明细");
        entry.setHttpMethod("GET");
        entry.setPath("/center-data/backend/artist-manager/detail/social-feed");
        entry.setParamDesc(Map.of(
            "artist_id", "艺人 ID，整数，必填，例如 10086",
            "platform_id", "平台ID：6=微博 7=抖音 18=B站 19=小红书"));
        return entry;
    }

    @Test
    @DisplayName("buildParamGuide：param_desc 键名与描述原样下放")
    void shouldExposeParamDescKeys() {
        DynamicApiToolCallback callback = new DynamicApiToolCallback(
            buildSocialFeedEntry(), HttpMethod.GET, Mockito.mock(TdcApiClient.class),
            List.of(), buildSocialFeedEntry().getParamDesc());

        JsonNode guide = callback.buildParamGuide();

        assertThat(guide.has("artist_id")).isTrue();
        assertThat(guide.has("platform_id")).isTrue();
        assertThat(guide.get("artist_id").asText()).contains("必填");
        assertThat(guide.get("platform_id").asText()).contains("7=抖音");
    }

    @Test
    @DisplayName("buildParamGuide：元数据补位 param_desc 未覆盖的参数，人工描述覆盖同名项")
    void shouldMergeMetadataAndParamDesc() {
        List<ApiParamMetadata> metadata = List.of(
            new ApiParamMetadata("artist_id", "query", "integer", true, "", "艺人主键", null),
            new ApiParamMetadata("page_num", "query", "integer", false, "1", "页码", null));
        ToolRegistryEntry entry = buildSocialFeedEntry();
        DynamicApiToolCallback callback = new DynamicApiToolCallback(
            entry, HttpMethod.GET, Mockito.mock(TdcApiClient.class), metadata, entry.getParamDesc());

        JsonNode guide = callback.buildParamGuide();

        // param_desc 人工描述覆盖元数据补位
        assertThat(guide.get("artist_id").asText()).contains("例如 10086");
        // 元数据独有参数补位成功（含类型与默认值）
        assertThat(guide.get("page_num").asText()).contains("integer");
        assertThat(guide.get("page_num").asText()).contains("1");
    }

    @Test
    @DisplayName("search_tools 结果：动态工具携带 params_schema 与键名提示")
    void shouldAttachParamGuideInSearchResults() throws Exception {
        DynamicApiToolCallback callback = new DynamicApiToolCallback(
            buildSocialFeedEntry(), HttpMethod.GET, Mockito.mock(TdcApiClient.class),
            List.of(), buildSocialFeedEntry().getParamDesc());
        ToolCatalog catalog = new ToolCatalog(List.of(), List.of(callback));
        ToolSearchMetaTool metaTool = new ToolSearchMetaTool(catalog);

        String result = metaTool.call("{\"query\":\"艺人 社交 内容\",\"limit\":5}");
        JsonNode array = MAPPER.readTree(result);

        assertThat(array.isArray()).isTrue();
        boolean found = false;
        for (JsonNode item : array) {
            if (item.path("name").asText().contains("social_feed")) {
                found = true;
                assertThat(item.has("params_schema")).isTrue();
                assertThat(item.path("params_schema").has("artist_id")).isTrue();
                assertThat(item.path("params_schema").has("platform_id")).isTrue();
                assertThat(item.path("note").asText()).contains("params_schema");
            }
        }
        assertThat(found).isTrue();
    }

    @Test
    @DisplayName("无参数信息的动态工具：不携带 params_schema，note 提示见 description")
    void shouldFallBackToDescriptionNoteWhenNoParams() throws Exception {
        ToolRegistryEntry entry = buildSocialFeedEntry();
        entry.setParamDesc(null);
        DynamicApiToolCallback callback = new DynamicApiToolCallback(
            entry, HttpMethod.GET, Mockito.mock(TdcApiClient.class), List.of());
        ToolCatalog catalog = new ToolCatalog(List.of(), List.of(callback));
        ToolSearchMetaTool metaTool = new ToolSearchMetaTool(catalog);

        String result = metaTool.call("{\"query\":\"艺人 社交\",\"limit\":5}");
        JsonNode array = MAPPER.readTree(result);

        for (JsonNode item : array) {
            if (item.path("name").asText().contains("social_feed")) {
                assertThat(item.has("params_schema")).isFalse();
                assertThat(item.path("note").asText()).contains("description");
            }
        }
    }
}
