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
            (SubagentControlService) null,
            new ToolCallGovernance(new AtomicInteger(0), new java.util.concurrent.ConcurrentHashMap<>()),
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

    // ======================== 2026-10-21 事故改造回归 ========================

    @Test
    @DisplayName("turn 内同参数短路缓存：第二次相同入参不执行下游，直接返回缓存 + 提示")
    void shouldReturnCachedResultForRepeatedCall() {
        Mockito.when(delegate.call(Mockito.anyString())).thenReturn("{\"plays\":67797649}");

        ToolCallbackEventWrapper wrapper = buildWrapper("tool_query");
        String first = wrapper.call("{\"id\":1}");
        String second = wrapper.call("{\"id\":1}");

        // 下游只执行一次（同参数重复调用被短路）
        Mockito.verify(delegate, Mockito.times(1)).call(Mockito.anyString());
        assertThat(second).contains("67797649").contains("相同参数");
        assertThat(first).doesNotContain("相同参数");
    }

    @Test
    @DisplayName("缓存 key 规范化：JSON 字段顺序不同但语义相同 → 命中缓存（2026-10-22 实测 miss 复现）")
    void shouldReturnCachedResultForSameParamsWithDifferentFieldOrder() {
        Mockito.when(delegate.call(Mockito.anyString())).thenReturn("{\"plays\":5211623}");

        ToolCallbackEventWrapper wrapper = buildWrapper("trend");
        // 实测场景：模型第一次 tsid 在前，第二次 end_date 在前，字段顺序不同
        String first = wrapper.call(
            "{\"tsid\":\"T10038997741\",\"sp_id_arr\":[86],\"start_date\":\"2024-06-01\",\"end_date\":\"2024-06-30\"}");
        String second = wrapper.call(
            "{\"end_date\":\"2024-06-30\",\"sp_id_arr\":[86],\"start_date\":\"2024-06-01\",\"tsid\":\"T10038997741\"}");

        // 语义相同 → 缓存命中，下游只执行一次
        Mockito.verify(delegate, Mockito.times(1)).call(Mockito.anyString());
        assertThat(second).contains("5211623").contains("相同参数");
    }

    @Test
    @DisplayName("缓存 key 规范化：数组顺序不同（语义不同）→ 不命中缓存，正常执行下游")
    void shouldNotShareCacheWhenArrayOrderDiffers() {
        Mockito.when(delegate.call(Mockito.anyString())).thenReturn("{\"plays\":100}");

        ToolCallbackEventWrapper wrapper = buildWrapper("trend");
        String first = wrapper.call("{\"sp_id_arr\":[86,112]}");
        String second = wrapper.call("{\"sp_id_arr\":[112,86]}");

        // 数组顺序是语义的一部分：不同顺序不共享缓存
        Mockito.verify(delegate, Mockito.times(2)).call(Mockito.anyString());
        assertThat(second).doesNotContain("相同参数");
    }

    @Test
    @DisplayName("硬上限拒后短路：首次拒绝后后续调用不再计数/落库，返回同一错误")
    void shouldShortCircuitAfterHardLimitRejected() {
        toolProperties.setMaxToolCallsPerTurn(1);
        Mockito.when(delegate.call(Mockito.anyString())).thenReturn("{\"plays\":100}");

        ToolCallbackEventWrapper wrapper = buildWrapper("tool_query");
        String first = wrapper.call("{\"id\":1}");
        String rejected = wrapper.call("{\"id\":2}");
        String rejectedAgain = wrapper.call("{\"id\":3}");

        assertThat(first).contains("plays");
        assertThat(rejected).contains("tool_call_limit").contains("已达上限");
        // 拒后短路：第二次被拒调用不再落日志（首次拒绝落 1 条，后续直接返回）
        Mockito.verify(mcpToolLogService, Mockito.times(1))
            .log(Mockito.anyString(), Mockito.anyString(), Mockito.anyString(),
                Mockito.eq("error"), Mockito.anyLong(), Mockito.any(), Mockito.any(),
                Mockito.any(), Mockito.any(), Mockito.any());
        assertThat(rejectedAgain).contains("tool_call_limit");
    }

    // ======================== 2026-10-27 续传协议改造回归 ========================

    @Test
    @DisplayName("续传协议：截断信封含 budget_chars/has_more/suggested_page_size/suggested_pages，hint 引导 exportData")
    void shouldCarryResumeProtocolMetaInEnvelope() throws Exception {
        String bigJson = buildLargeListJson(150, 100);
        Mockito.when(delegate.call(Mockito.anyString())).thenReturn(bigJson);

        String result = buildWrapper("tool_other").call("{}");

        JsonNode node = MAPPER.readTree(result);
        // 预算显式注入：模型不再靠反复试探猜预算（事故 12ad3134 中猜"约 3-4 万"白耗多轮）
        assertThat(node.path("budget_chars").asInt()).isEqualTo(8000);
        assertThat(node.path("has_more").asBoolean()).isTrue();
        // 建议分页：按"预算 / 单行均字符"反推，保底 10
        int suggested = node.path("suggested_page_size").asInt();
        assertThat(suggested).isGreaterThanOrEqualTo(10);
        // 建议页数 = ceil(data_total / suggested_page_size)
        assertThat(node.path("suggested_pages").asInt())
            .isEqualTo((150 + suggested - 1) / suggested);
        // hint 给出三选一续传动作，其中 exportData 引导是查询-预览-导出契约的入口
        assertThat(node.path("hint").asText()).contains("exportData");
        assertThat(node.path("hint").asText()).contains("suggested_page_size");
    }

    @Test
    @DisplayName("子 agent 软提醒联动 override：小上限时在 3/4 处触发收尾提示")
    void shouldAppendSoftNoticeDerivedFromOverride() {
        // 子 agent 上限 8 → 软提醒阈值 8*3/4=6：第 6 次调用结果应带收尾提示
        Mockito.when(delegate.getToolDefinition()).thenReturn(new ToolDefinition() {
            @Override
            public String name() {
                return "tool_query";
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
        Mockito.when(delegate.call(Mockito.anyString())).thenReturn("{\"plays\":100}");

        ToolCallbackEventWrapper wrapper = new ToolCallbackEventWrapper(delegate,
            (Sinks.Many<String>) null, MAPPER, sessionEventService, mcpToolLogService,
            toolProperties, concurrencyLimiter, (SubagentControlService) null,
            new ToolCallGovernance(new AtomicInteger(0), new java.util.concurrent.ConcurrentHashMap<>()),
            "sa-test01", 8, "session-test", "turn-test", null, null, null, null);

        // 依次调用 5 次（参数各不相同，避免命中缓存），第 5 次 used=5 < warn=6 不提示
        String fifth = null;
        for (int i = 1; i <= 5; i++) {
            fifth = wrapper.call("{\"id\":" + i + "}");
        }
        // 第 6 次 used=6 = warn(8*3/4) → 触发软提醒
        String sixth = wrapper.call("{\"id\":6}");

        assertThat(fifth).doesNotContain("尽快汇总");
        assertThat(sixth).contains("尽快汇总").contains("6/8");
    }
}
