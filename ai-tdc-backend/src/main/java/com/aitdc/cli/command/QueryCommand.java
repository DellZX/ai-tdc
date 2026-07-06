package com.aitdc.cli.command;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

import org.springframework.stereotype.Component;

import com.aitdc.mcp.tool.TdcTools;

import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;

/**
 * 直接调用 TDC 数据查询工具。
 *
 * <p>用法示例：{@code ai-tdc query queryChartData hot 2026-07-01}
 * 第一个参数为工具方法名，其余参数按顺序作为方法的 String 入参传入，
 * 未提供的可选参数以 null 占位。</p>
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Command(
    name = "query",
    description = "Query TDC data directly",
    mixinStandardHelpOptions = true
)
@Component
public class QueryCommand implements Runnable {

    private static final String AVAILABLE_TOOLS =
        "queryChartData, queryTrackMonitor, queryDouyinData, queryCopyrightData";

    private final TdcTools tdcTools;

    public QueryCommand(TdcTools tdcTools) {
        this.tdcTools = tdcTools;
    }

    @Parameters(index = "0", description = "Tool name to call")
    private String toolName;

    @Parameters(index = "1..*", description = "Tool arguments")
    private List<String> args;

    @Override
    public void run() {
        Method method = Arrays.stream(tdcTools.getClass().getMethods())
            .filter(m -> m.getName().equals(toolName))
            .filter(m -> m.getReturnType() == String.class)
            .filter(m -> m.getParameterTypes().length > 0
                && Arrays.stream(m.getParameterTypes()).allMatch(p -> p == String.class))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException(
                "Unknown tool: " + toolName + ". Available: " + AVAILABLE_TOOLS));
        try {
            Object[] invokeArgs = buildInvokeArgs(method);
            String result = (String) method.invoke(tdcTools, invokeArgs);
            System.out.println(result);
        } catch (Exception e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            System.err.println("Tool invocation failed: " + cause.getMessage());
        }
    }

    /**
     * 按方法形参个数组装入参，未提供的参数以 null 占位。
     */
    private Object[] buildInvokeArgs(Method method) {
        int paramCount = method.getParameterCount();
        Object[] invokeArgs = new Object[paramCount];
        int provided = args == null ? 0 : args.size();
        for (int i = 0; i < paramCount; i++) {
            invokeArgs[i] = i < provided ? args.get(i) : null;
        }
        return invokeArgs;
    }
}
