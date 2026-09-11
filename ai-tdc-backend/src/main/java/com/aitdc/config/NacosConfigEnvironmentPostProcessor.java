package com.aitdc.config;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.yaml.snakeyaml.Yaml;

import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.config.ConfigService;

/**
 * Nacos 配置中心环境后置处理器.
 *
 * <p>背景:项目不引入 spring-cloud-starter-alibaba-nacos-config(避免 Boot 4.0 版本冲突),
 * 因此用原生 nacos-client 在环境准备阶段拉取 Nacos 上的配置文件.
 *
 * <p>工作机制:
 * <ul>
 *   <li>仅当环境变量 NACOS_NAMESPACE 为 test/prod 时激活(本地开发不激活,继续用 application-local.yml)</li>
 *   <li>从 Nacos 拉取 data-id 为 ai-tdc-{namespace}.yaml 的配置(group 默认 CENTER_DATA_GROUP)</li>
 *   <li>解析 YAML 后以最高优先级注入 Spring Environment,覆盖本地 application.yml 的同名配置</li>
 * </ul>
 *
 * <p>Nacos 连接地址优先读 NACOS_SERVER_ADDR 环境变量,默认 nacos-web.taihe.com:80.
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
public class NacosConfigEnvironmentPostProcessor implements EnvironmentPostProcessor {

    /** 部署环境环境变量名:dev/test/prod 时激活 Nacos 配置拉取 */
    private static final String NAMESPACE_ENV_KEY = "NACOS_NAMESPACE";

    /** Nacos 服务地址环境变量名(可选,有默认值) */
    private static final String SERVER_ADDR_ENV_KEY = "NACOS_SERVER_ADDR";

    private static final String DEFAULT_SERVER_ADDR = "nacos-web.taihe.com:80";

    /** 配置文件在 Nacos 上的分组,与 center-data 的配置中心分组保持一致 */
    private static final String CONFIG_GROUP = "CENTER_DATA_GROUP";

    /** 拉取配置的超时时间(毫秒) */
    private static final long FETCH_TIMEOUT_MS = 5000L;

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        // 环境变量 NACOS_NAMESPACE 未设置或不在白名单时,视为本地开发,跳过
        String namespace = environment.getProperty(NAMESPACE_ENV_KEY);
        if (!"dev".equals(namespace) && !"test".equals(namespace) && !"prod".equals(namespace)) {
            return;
        }

        String serverAddr = environment.getProperty(SERVER_ADDR_ENV_KEY, DEFAULT_SERVER_ADDR);
        String dataId = "ai-tdc-" + namespace + ".yaml";
        String content = fetchConfig(serverAddr, namespace, dataId);

        // 拉取失败直接放行,让后续本地默认配置兜底(启动日志中能看到错误,便于排查)
        if (content == null || content.isBlank()) {
            // 注意:此阶段 logback 尚未初始化,slf4j 是 NOP,必须用 System.out 才能落到启动日志
            System.out.println("[nacos-config] WARN 配置为空,跳过注入: server-addr=" + serverAddr
                    + ", namespace=" + namespace + ", data-id=" + dataId);
            return;
        }

        // YAML 解析为嵌套 Map 后拍平成 a.b.c 形式的 key,适配 @Value("${a.b.c}") 取值
        Map<String, Object> flattened = new LinkedHashMap<>();
        flatten("", new Yaml().load(content), flattened);
        environment.getPropertySources().addFirst(new MapPropertySource("nacosConfig", flattened));
        // 同上:logback 未初始化,用 System.out 确保拉取结果可见、可验证
        System.out.println("[nacos-config] 已加载配置: server-addr=" + serverAddr
                + ", namespace=" + namespace + ", data-id=" + dataId
                + ", 配置项数量=" + flattened.size());
    }

    /**
     * 从 Nacos 拉取配置内容,失败返回 null(不抛异常,避免阻断启动).
     */
    private String fetchConfig(String serverAddr, String namespace, String dataId) {
        Properties props = new Properties();
        props.put("serverAddr", serverAddr);
        props.put("namespace", namespace);
        try {
            ConfigService configService = NacosFactory.createConfigService(props);
            return configService.getConfig(dataId, CONFIG_GROUP, FETCH_TIMEOUT_MS);
        } catch (Exception e) {
            // logback 未初始化,用 System.out 保证错误可见
            System.out.println("[nacos-config] ERROR 拉取配置失败: server-addr=" + serverAddr
                    + ", namespace=" + namespace + ", data-id=" + dataId + ", error=" + e.getMessage());
            e.printStackTrace();
            return null;
        }
    }

    /**
     * 递归拍平嵌套 Map:{"a":{"b":1}} -> {"a.b":1}.
     *
     * @param prefix 当前层级的前缀(顶层为空串)
     * @param node   当前节点(可能是 Map/List/标量)
     * @param result 拍平结果,最终交给 MapPropertySource
     */
    private void flatten(String prefix, Object node, Map<String, Object> result) {
        if (!(node instanceof Map<?, ?> map)) {
            // List/标量直接落到父级 key 上(如 "tools.direct-mount-tools" 对应 List)
            result.put(prefix, node);
            return;
        }
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            String key = prefix.isEmpty() ? String.valueOf(entry.getKey()) : prefix + "." + entry.getKey();
            flatten(key, entry.getValue(), result);
        }
    }
}
