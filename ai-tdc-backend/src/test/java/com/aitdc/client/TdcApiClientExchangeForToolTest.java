package com.aitdc.client;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.aitdc.dto.ToolApiResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * TdcApiClient 统一交换入口分流测试集（2026-10-20 事故回归）：
 * export 接口响应是 xlsx 字节流，必须按 content-type 在字节层面区分，
 * 不能按 String 解码（会污染二进制且引入 \u0000）。
 *
 * @author ai-tdc
 * @date 2026-10-20
 */
class TdcApiClientExchangeForToolTest {

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final TdcApiClient client = new TdcApiClient(builder.build(), "https://test-tdc.taihe.com/center-data");

    @Test
    @DisplayName("JSON 响应按文本解码返回（file=false）")
    void shouldReturnTextForJsonResponse() {
        server.expect(requestTo("https://test-tdc.taihe.com/center-data/backend/track-mkt-kpi/old/query-prog?plat_id=0"))
            .andExpect(method(org.springframework.http.HttpMethod.GET))
            .andRespond(withSuccess("{\"list\":[]}", MediaType.APPLICATION_JSON));

        ToolApiResponse response = client.exchangeForTool(com.aitdc.model.HttpMethod.GET,
            "/backend/track-mkt-kpi/old/query-prog", java.util.Map.of("plat_id", "0"), null);

        assertThat(response.file()).isFalse();
        assertThat(response.text()).isEqualTo("{\"list\":[]}");
    }

    @Test
    @DisplayName("xlsx 字节流（PK 头）按文件返回，Content-Disposition 文件名解析成功")
    void shouldReturnFileForXlsxResponse() {
        byte[] xlsx = {0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x00, 0x00};
        // DefaultResponseCreator.headers 只接收 HttpHeaders 对象，需显式构建（内部是 putAll 合并，不会覆盖 content-type）
        HttpHeaders responseHeaders = new HttpHeaders();
        responseHeaders.set(HttpHeaders.CONTENT_DISPOSITION,
            "attachment; filename*=UTF-8''%E8%80%81%E6%AD%8CKPI.xlsx");
        server.expect(requestTo("https://test-tdc.taihe.com/center-data/backend/track-mkt-kpi/old/export-data"))
            .andExpect(method(org.springframework.http.HttpMethod.GET))
            .andRespond(withSuccess(xlsx, MediaType.APPLICATION_OCTET_STREAM)
                .headers(responseHeaders));

        ToolApiResponse response = client.exchangeForTool(com.aitdc.model.HttpMethod.GET,
            "/backend/track-mkt-kpi/old/export-data", null, null);

        assertThat(response.file()).isTrue();
        assertThat(response.bytes()).isEqualTo(xlsx);
        assertThat(response.fileName()).isEqualTo("老歌KPI.xlsx");
        assertThat(response.contentType()).contains("octet-stream");
    }

    @Test
    @DisplayName("无 Content-Disposition 时按路径尾段 + 时间戳兜底命名")
    void shouldFallbackFileNameWithoutDisposition() {
        byte[] data = {0x50, 0x4B, 0x03, 0x04};
        server.expect(requestTo("https://test-tdc.taihe.com/center-data/backend/track-mkt-kpi/old/export-year-data"))
            .andRespond(withSuccess(data, MediaType.APPLICATION_OCTET_STREAM));

        ToolApiResponse response = client.exchangeForTool(com.aitdc.model.HttpMethod.GET,
            "/backend/track-mkt-kpi/old/export-year-data", null, null);

        assertThat(response.file()).isTrue();
        assertThat(response.fileName()).startsWith("export-year-data_");
    }

    @Test
    @DisplayName("POST 文件响应：body 正常携带且文件分流生效")
    void shouldPostBodyAndDetectFile() {
        byte[] pdf = {0x25, 0x50, 0x44, 0x46};
        server.expect(requestTo("https://test-tdc.taihe.com/center-data/backend/report/render"))
            .andExpect(method(org.springframework.http.HttpMethod.POST))
            .andRespond(withSuccess(pdf, MediaType.APPLICATION_PDF));

        ToolApiResponse response = client.exchangeForTool(com.aitdc.model.HttpMethod.POST,
            "/backend/report/render", null, java.util.Map.of("year", 2026));

        assertThat(response.file()).isTrue();
        assertThat(response.bytes()).isEqualTo(pdf);
    }
}
