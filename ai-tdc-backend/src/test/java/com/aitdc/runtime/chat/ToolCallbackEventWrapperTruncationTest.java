package com.aitdc.runtime.chat;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import com.aitdc.config.ToolExecutionProperties;
import com.aitdc.service.chat.SessionEventService;
import com.aitdc.service.mcp.McpToolLogService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import reactor.core.publisher.Sinks;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 工具结果截断治理测试集（2026-10-20 事故回归）：
 * 老歌KPI query-prog 无分页、130 余条全字段 JSON 超 8000 静默截断，
 * 模型误把半截列表当全量算排名导致榜单缺歌。本测试集覆盖三刀改造中的
 * 全局字符预算（50000）与结构化截断元信息。
 *
 * @author ai-tdc
 * @date 2026-10-20
 */
class ToolCallbackEventWrapperTruncationTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ToolCallback delegate;
    private SessionEventService sessionEventService;
    private McpToolLogService mcpToolLogService;
    private ToolConcurrencyLimiter concurrencyLimiter;
    private ToolExecutionProperties toolProperties;

    @BeforeEach
    void setUp() {
        delegate = Mockito.mock(ToolCallback.class);
        sessionEventService = Mockito.mock(SessionEventService.class);
        mcpToolLogService = Mockito.mock(McpToolLogService.class);
        concurrencyLimiter = Mockito.mock(ToolConcurrencyLimiter.class);
        Mockito.when(concurrencyLimiter.tryAcquire(Mockito.anyString(), Mockito.anyLong()))
            .thenReturn(new ToolPermit(ToolPermitStatus.ACQUIRED, "g-1", "t-1"));
        // 测试用小预算（8000）便于构造数据；生产 yml 全局配置 50000
        toolProperties = new ToolExecutionProperties();
        toolProperties.setMaxResultChars(8000);
    }

    /** 构造包装器：sink 传 null（不测 SSE 事件），主 agent 模式 */
    private ToolCallbackEventWrapper buildWrapper(String toolName) {
        Mockito.when(delegate.getToolDefinition()).thenReturn(new ToolDefinition() {
            @Override
            public String name() {
                return toolName;
            }

            @Override
            public String description() {
                return "test tool";
            }

            @Override
            public String inputSchema() {
                return "{}";
            }
        });
        return new ToolCallbackEventWrapper(delegate, (Sinks.Many<String>) null, MAPPER,
            sessionEventService, mcpToolLogService, toolProperties, concurrencyLimiter,
            (SubagentControlService) null, new AtomicInteger(0),
            null, 0, "session-test", "turn-test", null, null, null, null);
    }

    /** 构造 center-data 主流响应结构的大 JSON */
    private String buildLargeListJson(int itemCount, int paddingPerItem) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"code\":0,\"msg\":\"\",\"data\":{\"total\":").append(itemCount)
            .append(",\"list\":[");
        for (int i = 0; i < itemCount; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append("{\"track_name\":\"歌曲").append(i).append("\",")
                .append("\"curr_est_rev\":").append(i * 100).append(",")
                .append("\"padding\":\"").append("x".repeat(paddingPerItem)).append("\"}");
        }
        sb.append("]}}");
        return sb.toString();
    }

    @Test
    @DisplayName("全局预算：超过 max-result-chars 的 JSON 结果触发截断")
    void shouldUseGlobalBudgetWhenNoOverride() throws Exception {
        String bigJson = buildLargeListJson(150, 100);
        Mockito.when(delegate.call(Mockito.anyString())).thenReturn(bigJson);

        String result = buildWrapper("tool_other").call("{}");

        JsonNode node = MAPPER.readTree(result);
        assertThat(node.path("truncated").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("结构化截断：JSON 结果截断时包装为合法 JSON，含 total/列表长度/字段清单/partial_result")
    void shouldWrapTruncatedJsonWithMeta() throws Exception {
        String bigJson = buildLargeListJson(150, 100);
        Mockito.when(delegate.call(Mockito.anyString())).thenReturn(bigJson);

        String result = buildWrapper("tool_other").call("{}");

        JsonNode node = MAPPER.readTree(result);
        assertThat(node.path("truncated").asBoolean()).isTrue();
        assertThat(node.path("data_total").asInt()).isEqualTo(150);
        assertThat(node.path("list_size").asInt()).isEqualTo(150);
        assertThat(node.path("total_chars").asInt()).isEqualTo(bigJson.length());
        // available_fields 提取自首元素，模型据此可传 fields 精准裁剪重试
        JsonNode fields = node.path("available_fields");
        assertThat(fields.isArray()).isTrue();
        assertThat(fields.toString()).contains("track_name").contains("curr_est_rev");
        // partial_result 保留截断原文开头，hint 引导重试
        assertThat(node.path("partial_result").asText()).startsWith("{\"code\":0");
        assertThat(node.path("hint").asText()).contains("fields");
        // 包装结果整体必须是合法 JSON（落库 jsonb 可存）
        assertThat(result).startsWith("{").endsWith("}");
    }

    @Test
    @DisplayName("非 JSON 结果截断：退回纯文本追加提示的旧模式")
    void shouldFallbackTextNoticeForNonJson() {
        Mockito.when(delegate.call(Mockito.anyString()))
            .thenReturn("纯文本结果 ".repeat(2000));

        String result = buildWrapper("tool_other").call("{}");

        assertThat(result.length()).isLessThan(8300);
        assertThat(result).endsWith("缩小查询范围或分页查询]");
    }

    @Test
    @DisplayName("预算内结果原样返回，不做任何包装")
    void shouldPassThroughWithinBudget() {
        String smallJson = buildLargeListJson(3, 10);
        Mockito.when(delegate.call(Mockito.anyString())).thenReturn(smallJson);

        String result = buildWrapper("tool_other").call("{}");

        assertThat(result).isEqualTo(smallJson);
    }
}
