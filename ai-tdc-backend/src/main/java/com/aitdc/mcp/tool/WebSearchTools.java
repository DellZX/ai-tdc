package com.aitdc.mcp.tool;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.service.mcp.McpToolLogService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * 联网搜索工具集（博查 + Tavily 双通道）。
 *
 * <p>provider 路由策略：默认走博查（国内直连稳定、中文质量好）；
 * 查询内容偏海外/英文（如海外新闻、国外产品、英文技术资料）时用 Tavily。</p>
 *
 * <p>费用留痕：每次调用通过 {@link LocalToolSupport#run} 写入 tool 调用日志表
 * （记录 provider/query/结果数/成功失败/耗时），作为 API 费用报销与审计的凭据。</p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Component
public class WebSearchTools extends LocalToolSupport {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 博查 Web Search API */
    private static final String BOCHA_API = "https://api.bochaai.com/v1/web-search";

    /** Tavily Search API */
    private static final String TAVILY_API = "https://api.tavily.com/search";

    /** 单次返回结果条数上限，控制上下文 token 开销 */
    private static final int MAX_RESULTS = 5;

    /** HTTP 请求超时（秒），避免拖垮对话链路的工具超时 */
    private static final int HTTP_TIMEOUT_SECONDS = 15;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private final String bochaApiKey;
    private final String tavilyApiKey;

    public WebSearchTools(McpToolLogService mcpToolLogService,
                          @Value("${ai.tdc.websearch.bocha-api-key:}") String bochaApiKey,
                          @Value("${ai.tdc.websearch.tavily-api-key:}") String tavilyApiKey) {
        super(mcpToolLogService);
        this.bochaApiKey = bochaApiKey;
        this.tavilyApiKey = tavilyApiKey;
    }

    @Tool(description = "联网搜索公开网络信息。当用户询问实时新闻、最新动态、公开网络资料等"
            + "模型训练数据无法覆盖的内容时使用。"
            + "provider 路由：默认 bocha（国内信息、中文内容）；查询海外/英文内容时选 tavily。"
            + "参数：query（搜索关键词，必填）、provider（bocha 或 tavily，可选，默认 bocha）、"
            + "freshness（时效过滤，可选：oneDay/oneWeek/oneMonth/oneYear，默认不限）。"
            + "返回前 5 条结果的标题、链接、摘要；需要正文细节时可用 fetch_url 抓取某条链接。")
    public String webSearch(
            @ToolParam(description = "搜索关键词，如：2026年华语数字专辑销量趋势") String query,
            @ToolParam(description = "搜索服务：bocha（国内优先，默认）或 tavily（海外/英文内容）",
                    required = false) String provider,
            @ToolParam(description = "时效过滤：oneDay/oneWeek/oneMonth/oneYear，不传则不限",
                    required = false) String freshness) {
        return run("webSearch", "query=" + query + ", provider=" + provider, () -> {
            String resolved = resolveProvider(provider);
            return "tavily".equals(resolved)
                    ? searchTavily(query)
                    : searchBocha(query, freshness);
        });
    }

    /** 确定 provider：未指定默认博查；显式指定 tavily 走海外通道 */
    private String resolveProvider(String provider) {
        if (provider == null || provider.isBlank() || "bocha".equalsIgnoreCase(provider)) {
            return "bocha";
        }

        if ("tavily".equalsIgnoreCase(provider)) {
            return "tavily";
        }

        throw new IllegalArgumentException("不支持的 provider：" + provider + "，仅支持 bocha / tavily");
    }

    /** 博查搜索：返回标题/URL/摘要的紧凑文本，附带 siteName 便于模型判断来源权威性 */
    private String searchBocha(String query, String freshness) {
        if (bochaApiKey == null || bochaApiKey.isBlank()) {
            throw new IllegalStateException("博查 API Key 未配置（ai.tdc.websearch.bocha-api-key），无法执行国内搜索");
        }

        ObjectNode body = MAPPER.createObjectNode();
        body.put("query", query);
        body.put("count", MAX_RESULTS);
        body.put("summary", true);
        // 博查 freshness 枚举：noLimit/oneDay/oneWeek/oneMonth/oneYear，与工具入参对齐
        body.put("freshness", freshness == null || freshness.isBlank() ? "noLimit" : freshness);

        JsonNode data = postJson(BOCHA_API, "Bearer " + bochaApiKey, body);
        JsonNode pages = data.path("data").path("webPages").path("value");
        if (!pages.isArray() || pages.isEmpty()) {
            return "博查搜索无结果，建议调整关键词或改用 tavily 查询海外内容。";
        }

        StringBuilder sb = new StringBuilder("博查搜索结果（").append(pages.size()).append(" 条）：\n");
        for (int i = 0; i < pages.size(); i++) {
            JsonNode item = pages.get(i);
            sb.append(i + 1).append(". ").append(item.path("name").asText())
                    .append("\n   链接: ").append(item.path("url").asText())
                    .append("\n   来源: ").append(item.path("siteName").asText())
                    .append("\n   摘要: ").append(truncate(item.path("summary").asText(
                            item.path("snippet").asText()), 200))
                    .append("\n");
        }

        return sb.toString();
    }

    /** Tavily 搜索：海外/英文内容通道，返回结构已为 LLM 优化 */
    private String searchTavily(String query) {
        if (tavilyApiKey == null || tavilyApiKey.isBlank()) {
            throw new IllegalStateException("Tavily API Key 未配置（ai.tdc.websearch.tavily-api-key），无法执行海外搜索");
        }

        ObjectNode body = MAPPER.createObjectNode();
        body.put("query", query);
        body.put("max_results", MAX_RESULTS);

        JsonNode data = postJson(TAVILY_API, "Bearer " + tavilyApiKey, body);
        JsonNode results = data.path("results");
        if (!results.isArray() || results.isEmpty()) {
            return "Tavily 搜索无结果，建议调整关键词或改用 bocha 查询国内内容。";
        }

        StringBuilder sb = new StringBuilder("Tavily 搜索结果（").append(results.size()).append(" 条）：\n");
        for (int i = 0; i < results.size(); i++) {
            JsonNode item = results.get(i);
            sb.append(i + 1).append(". ").append(item.path("title").asText())
                    .append("\n   链接: ").append(item.path("url").asText())
                    .append("\n   摘要: ").append(truncate(item.path("content").asText(), 200))
                    .append("\n");
        }

        return sb.toString();
    }

    /** 统一 POST JSON 请求：非 200 抛结构化异常，供工具日志记录失败原因 */
    private JsonNode postJson(String url, String bearer, ObjectNode body) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(HTTP_TIMEOUT_SECONDS))
                    .header("Authorization", bearer)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(body)))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new IllegalStateException("搜索服务响应异常：HTTP " + response.statusCode()
                        + "，body=" + truncate(response.body(), 300));
            }

            return MAPPER.readTree(response.body());
        } catch (HttpTimeoutException e) {
            throw new IllegalStateException("搜索服务请求超时（" + HTTP_TIMEOUT_SECONDS + "s）", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("搜索服务请求被中断", e);
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("搜索服务调用失败：" + e.getMessage(), e);
        }
    }

    /** 截断文本，控制返回给模型的 token 开销 */
    private String truncate(String text, int maxLength) {
        if (text == null || text.length() <= maxLength) {
            return text == null ? "" : text;
        }

        return text.substring(0, maxLength) + "...";
    }
}
