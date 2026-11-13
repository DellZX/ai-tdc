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
 * call_tool 循环检测分级干预测试集（2026-11-11 第 4 项改造回归）：
 * AA 同指纹连击软干预 / AB 两指纹严格交替硬打断 / 滑动窗口多样性停滞盘点提示。
 * 指纹 = 工具名 + 归一化入参，与同参数缓存 key 同构，缓存命中同样计入指纹历史。
 *
 * @author ai-tdc
 * @date 2026-11-12
 */
class ToolCallbackEventWrapperLoopDetectionTest {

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
        // 默认阈值即生产配置：AA 连击 3 / AB 交替 2 轮（窗口 4）/ 多样性窗口 10 最低 3 种
        toolProperties = new ToolExecutionProperties();
        Mockito.when(delegate.getToolDefinition()).thenReturn(new ToolDefinition() {
            @Override
            public String name() {
                return "loop_test_tool";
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
    }

    /** 构造包装器：每次测试用独立 governance 状态，模拟一个 agent 的一轮 */
    private ToolCallbackEventWrapper buildWrapper() {
        return new ToolCallbackEventWrapper(delegate, (Sinks.Many<String>) null, MAPPER,
            sessionEventService, mcpToolLogService, toolProperties, concurrencyLimiter,
            (SubagentControlService) null,
            new ToolCallGovernance(new AtomicInteger(0), new java.util.concurrent.ConcurrentHashMap<>()),
            null, 0, "session-test", "turn-test", null, null, null, null);
    }

    @Test
    @DisplayName("AA 模式：同参数连续 3 次后第 4 次被软拦截，注入反思提示")
    void shouldBlockFourthIdenticalCallWithReflectionHint() throws Exception {
        Mockito.when(delegate.call(Mockito.anyString())).thenReturn("{\"ok\":true}");
        ToolCallbackEventWrapper wrapper = buildWrapper();

        wrapper.call("{\"page\":1}"); // 第 1 次：真实执行
        wrapper.call("{\"page\":1}"); // 第 2 次：缓存命中
        wrapper.call("{\"page\":1}"); // 第 3 次：缓存命中（尾部连击=2 未达阈值）
        String fourth = wrapper.call("{\"page\":1}"); // 第 4 次：连击达 3 → AA 拦截

        JsonNode node = MAPPER.readTree(fourth);
        assertThat(node.path("error_code").asText()).isEqualTo("loop_repeated");
        assertThat(node.path("error_message").asText()).contains("相同的参数调用");
        // 拦截不执行 delegate：真实执行只有第 1 次
        Mockito.verify(delegate, Mockito.times(1)).call(Mockito.anyString());
    }

    @Test
    @DisplayName("AA 模式：同一指纹只拦一次，坚持重试放行继续返回结果")
    void shouldAllowRetryAfterAaInterventionOnce() throws Exception {
        Mockito.when(delegate.call(Mockito.anyString())).thenReturn("{\"ok\":true}");
        ToolCallbackEventWrapper wrapper = buildWrapper();

        wrapper.call("{\"page\":1}");
        wrapper.call("{\"page\":1}");
        wrapper.call("{\"page\":1}");
        String blocked = wrapper.call("{\"page\":1}"); // 第 4 次：AA 拦截
        String retried = wrapper.call("{\"page\":1}"); // 坚持重试：放行（缓存命中）

        assertThat(MAPPER.readTree(blocked).path("error_code").asText()).isEqualTo("loop_repeated");
        assertThat(retried).contains("\"ok\":true").contains("请勿重复调用相同参数");
    }

    @Test
    @DisplayName("不同参数不触发 AA：交替查询不同页码属正常翻页行为")
    void shouldNotBlockDistinctParams() throws Exception {
        Mockito.when(delegate.call(Mockito.anyString())).thenReturn("{\"ok\":true}");
        ToolCallbackEventWrapper wrapper = buildWrapper();

        String r1 = wrapper.call("{\"page\":1}");
        String r2 = wrapper.call("{\"page\":2}");
        String r3 = wrapper.call("{\"page\":3}");

        assertThat(r1).contains("\"ok\":true");
        assertThat(r2).contains("\"ok\":true");
        assertThat(r3).contains("\"ok\":true");
        Mockito.verify(delegate, Mockito.times(3)).call(Mockito.anyString());
    }

    @Test
    @DisplayName("AB 模式：A→B→A→B 交替 2 轮后第 5 次 A 被硬打断")
    void shouldBlockFifthCallInStrictAlternation() throws Exception {
        Mockito.when(delegate.call(Mockito.anyString())).thenReturn("{\"ok\":true}");
        ToolCallbackEventWrapper wrapper = buildWrapper();

        wrapper.call("{\"type\":\"A\"}"); // 执行 [A]
        wrapper.call("{\"type\":\"B\"}"); // 执行 [A,B]
        wrapper.call("{\"type\":\"A\"}"); // 缓存命中 [A,B,A]
        wrapper.call("{\"type\":\"B\"}"); // 缓存命中 [A,B,A,B]
        String fifth = wrapper.call("{\"type\":\"A\"}"); // 窗口满且严格交替 → AB 硬打断

        JsonNode node = MAPPER.readTree(fifth);
        assertThat(node.path("error_code").asText()).isEqualTo("loop_oscillation");
        assertThat(node.path("error_message").asText()).contains("横跳").contains("重新规划");
    }

    @Test
    @DisplayName("AB 模式：跳出交替对的新调用 C 不被误伤")
    void shouldNotBlockNewPlanAfterAlternation() throws Exception {
        Mockito.when(delegate.call(Mockito.anyString())).thenReturn("{\"ok\":true}");
        ToolCallbackEventWrapper wrapper = buildWrapper();

        wrapper.call("{\"type\":\"A\"}");
        wrapper.call("{\"type\":\"B\"}");
        wrapper.call("{\"type\":\"A\"}");
        wrapper.call("{\"type\":\"B\"}");
        wrapper.call("{\"type\":\"A\"}"); // AB 拦截
        String replanned = wrapper.call("{\"type\":\"C\"}"); // 重新规划：新指纹放行

        JsonNode node = MAPPER.readTree(replanned);
        assertThat(node.has("error_code")).isFalse();
        assertThat(replanned).contains("\"ok\":true");
        Mockito.verify(delegate, Mockito.times(3)).call(Mockito.anyString()); // A/B/C 各一次真实执行
    }

    @Test
    @DisplayName("多样性停滞：窗口内仅 2 种指纹时追加一次盘点提示，且不再重复提示")
    void shouldAppendDiversityNoticeOnce() throws Exception {
        Mockito.when(delegate.call(Mockito.anyString())).thenReturn("{\"ok\":true}");
        ToolCallbackEventWrapper wrapper = buildWrapper();

        // 构造 10 次调用仅 2 种指纹且不构成严格交替（B,B 双击避开 AB 检测）
        String normal = wrapper.call("{\"type\":\"B\"}");      // 执行
        wrapper.call("{\"type\":\"B\"}");                      // 缓存命中
        wrapper.call("{\"type\":\"A\"}");                      // 执行
        wrapper.call("{\"type\":\"A\"}");                      // 缓存命中
        wrapper.call("{\"type\":\"B\"}");                      // 缓存命中
        wrapper.call("{\"type\":\"B\"}");                      // 缓存命中
        wrapper.call("{\"type\":\"A\"}");                      // 缓存命中
        wrapper.call("{\"type\":\"A\"}");                      // 缓存命中
        wrapper.call("{\"type\":\"B\"}");                      // 缓存命中（窗口凑满 10）
        String tenth = wrapper.call("{\"type\":\"B\"}");       // 第 10 次后窗口 distinct=2 < 3 → 盘点提示

        assertThat(normal).doesNotContain("盘点已完成的部分");
        assertThat(tenth).contains("盘点已完成的部分").contains("仅 2 种不同调用");
        String eleventh = wrapper.call("{\"type\":\"B\"}");
        assertThat(eleventh).doesNotContain("盘点已完成的部分"); // 每 agent 每轮只提示一次
    }
}
