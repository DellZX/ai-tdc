package com.aitdc.mcp.tool;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import com.aitdc.Application;
import com.aitdc.context.AuthContextHolder;
import com.aitdc.context.ChatContextHolder;

/**
 * HumanBridgeTools 端到端验证（真实飞书建群）。
 *
 * <p>验证链路：ThreadLocal 上下文注入 → 读 fab_action 配置（find-dev）→
 * 邮箱查 open_id → 真实建群 → 拉人（提问人 + mayifang）→ 群发问题清单。
 * 运行后需人工解散测试群（chat_id 见 ai-tdc 日志 Human bridge group created 行）。</p>
 *
 * <p><b>环境变量守卫</b>：本测试会真实创建飞书群（副作用外呼），日常 {@code mvn test}
 * 默认跳过；需要显式验证时带 {@code HUMAN_BRIDGE_E2E=true} 执行，例如：
 * {@code HUMAN_BRIDGE_E2E=true mvn test -Dtest=HumanBridgeToolsE2ETest}。</p>
 *
 * @author ai-tdc
 * @date 2026-10-21
 */
@SpringBootTest(classes = Application.class)
@EnabledIfEnvironmentVariable(named = "HUMAN_BRIDGE_E2E", matches = "true")
class HumanBridgeToolsE2ETest {

    @Autowired
    private HumanBridgeTools humanBridgeTools;

    @Test
    void bridgeToHumanShouldCreateGroupWithConfiguredTargets() {
        // 模拟 ToolCallbackEventWrapper 在工具调用线程注入的上下文
        AuthContextHolder.setUserEmail("fanzongxuan@taihe.com");
        ChatContextHolder.setFabActionKey("find-dev");
        try {
            String result = humanBridgeTools.bridgeToHuman(
                    "E2E验证",
                    "[\"track-mkt-kpi 接口的 plat_id 口径是什么？\",\"能否支持按周筛选？\"]",
                    "端到端验证 human_bridge 建群链路");
            System.out.println("bridgeToHuman result: " + result);
            org.junit.jupiter.api.Assertions.assertTrue(result.contains("\"bridged\":true"),
                    "建群应成功，实际返回: " + result);
        } finally {
            AuthContextHolder.clear();
            ChatContextHolder.clear();
        }
    }
}
