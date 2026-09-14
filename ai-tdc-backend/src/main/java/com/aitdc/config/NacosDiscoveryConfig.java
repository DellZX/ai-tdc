package com.aitdc.config;

import java.util.Properties;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.web.context.WebApplicationContext;

import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.exception.NacosException;
import com.alibaba.nacos.api.naming.NamingService;
import com.alibaba.nacos.api.naming.pojo.Instance;

import jakarta.annotation.PreDestroy;

/**
 * Nacos 服务发现配置.
 *
 * <p>用 nacos-client 1.3.0(与 nacos-web.taihe.com 服务端版本一致)手动注册 ai-tdc,
 * 不引入 spring-cloud-starter-alibaba-nacos-discovery,避免 Boot 4.0 版本冲突。
 * 已通过 nacos-demo 验证 nacos-client 1.3.0 在 Boot 4.0.7 + Java 25 下可正常工作。
 *
 * <p>注意:CLI 模式(WebApplicationType.NONE)下不注册,避免端口为空导致注册失败。
 *
 * @author ai-tdc
 * @date 2026-07-29
 */
@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class NacosDiscoveryConfig {

    private static final Logger log = LoggerFactory.getLogger(NacosDiscoveryConfig.class);

    @Value("${tdc.api.nacos.server-addr}")
    private String serverAddr;

    @Value("${tdc.api.nacos.namespace}")
    private String namespace;

    /**
     * 注册到 Nacos 的分组,必须与 gateway 服务发现的分组一致才能被发现.
     * center-data 注册在 CENTER_SERVER_GROUP,ai-tdc 跟随同组.
     */
    @Value("${tdc.api.nacos.register-group:CENTER_SERVER_GROUP}")
    private String registerGroup;

    /**
     * 注册 IP:优先取配置文件的 tdc.api.nacos.register-ip;
     * 未配置时兜底读部署机环境变量 NACOS_REGISTER_IP(嵌套占位符);
     * 都没有才用 127.0.0.1(仅本机调试可用,网关跨机 lb 会解析到错误机器)。
     */
    @Value("${tdc.api.nacos.register-ip:${NACOS_REGISTER_IP:127.0.0.1}}")
    private String registerIp;

    /**
     * 注册开关.默认开启(本地与服务器均注册);
     * 仅在不希望本实例被服务发现时设为 false.
     */
    @Value("${tdc.api.nacos.register-enabled:true}")
    private boolean registerEnabled;

    @Value("${spring.application.name:ai-tdc}")
    private String applicationName;

    @Value("${server.port:0}")
    private int serverPort;

    private final ApplicationContext applicationContext;
    private NamingService namingService;
    private boolean registered = false;

    public NacosDiscoveryConfig(ApplicationContext applicationContext) {
        this.applicationContext = applicationContext;
    }

    /**
     * 初始化 NamingService(1.3.0 API).
     * 用单线程 executor 处理回调,避免阻塞主流程。
     */
    @Bean
    public NamingService namingService() throws NacosException {
        Properties props = new Properties();
        props.put("serverAddr", serverAddr);
        props.put("namespace", namespace);
        // 用 ThreadPoolExecutor 显式构造,避免 Executors 隐式使用无界队列导致 OOM 风险
        Executor executor = new ThreadPoolExecutor(
                1, 1,
                0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(128),
                r -> {
                    Thread t = new Thread(r, "nacos-callback");
                    t.setDaemon(true);
                    return t;
                },
                new ThreadPoolExecutor.AbortPolicy());
        props.put("executor", executor);
        NamingService service = NacosFactory.createNamingService(props);
        log.info("NamingService 初始化完成: server-addr={}, namespace={}", serverAddr, namespace);
        return service;
    }

    /**
     * 应用就绪后注册自己到 Nacos.
     * 用 ApplicationReadyEvent 确保端口已绑定,避免启动阶段注册失败。
     * 端口为 0(CLI 模式)时跳过注册。
     */
    @EventListener(ApplicationReadyEvent.class)
    public void registerSelf() {
        if (!(applicationContext instanceof WebApplicationContext)) {
            log.info("CLI 模式(非 WebApplicationContext),跳过 Nacos 注册");
            return;
        }
        if (serverPort <= 0) {
            log.info("CLI 模式(server.port={}),跳过 Nacos 注册", serverPort);
            return;
        }
        if (!registerEnabled) {
            log.info("Nacos 注册已关闭(td.api.nacos.register-enabled=false),跳过注册");
            return;
        }
        try {
            namingService = namingService();
            Instance instance = new Instance();
            instance.setIp(registerIp);
            instance.setPort(serverPort);
            instance.setWeight(1.0);
            // 指定 group 注册(与 center-data 同组),默认 DEFAULT_GROUP 会导致 gateway 发现不到
            namingService.registerInstance(applicationName, registerGroup, instance);
            registered = true;
            log.info("已注册服务 {} -> {}:{} (group={})", applicationName, registerIp, serverPort, registerGroup);
        } catch (NacosException e) {
            // 注册失败不影响主流程,仅记录错误(ai-tdc 仍可作为纯消费方运行)
            log.error("注册到 Nacos 失败: {}", e.getMessage(), e);
        }
    }

    /**
     * 应用关闭时注销服务,避免 Nacos 残留下线实例.
     */
    @PreDestroy
    public void deregisterSelf() {
        if (!registered || namingService == null) {
            return;
        }
        try {
            namingService.deregisterInstance(applicationName, registerGroup, registerIp, serverPort);
            log.info("已从 Nacos 注销服务 {}", applicationName);
        } catch (NacosException e) {
            log.warn("注销 Nacos 服务失败: {}", e.getMessage());
        }
    }
}
