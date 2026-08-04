package com.aitdc.client;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.alibaba.nacos.api.exception.NacosException;
import com.alibaba.nacos.api.naming.NamingService;
import com.alibaba.nacos.api.naming.pojo.Instance;

/**
 * center-data 服务定位器:从 Nacos 查询健康实例并轮询选择.
 *
 * <p>替代原来硬编码的 http://10.20.120.173:8088/center-data,
 * 通过 Nacos 服务发现动态获取 center-data 实例地址,支持多实例负载均衡。
 *
 * <p>轮询策略:用 AtomicInteger 做简单 round-robin,失败时自动切换到下一个实例。
 * 若 Nacos 查不到实例(如 center-data 未启动),回退到配置的兜底地址,保证启动不阻塞。
 *
 * @author ai-tdc
 * @date 2026-07-29
 */
@Component
public class CenterDataServiceLocator {

    private static final Logger log = LoggerFactory.getLogger(CenterDataServiceLocator.class);

    private final NamingService namingService;

    @Value("${tdc.api.nacos.center-data-service-name:center-data}")
    private String centerDataServiceName;

    /**
     * center-data 在 Nacos 注册的分组名.
     * center-data 用的是 CENTER_SERVER_GROUP(不是默认的 DEFAULT_GROUP),
     * 必须传给 getAllInstances 才能查到实例,否则会一直走 fallback URL。
     */
    @Value("${tdc.api.nacos.center-data-group:CENTER_SERVER_GROUP}")
    private String centerDataGroupName;

    @Value("${tdc.api.context-path:/center-data}")
    private String contextPath;

    /** 兜底地址:Nacos 查不到实例时用,避免启动阶段 center-data 未注册导致 ai-tdc 起不来 */
    @Value("${tdc.api.fallback-base-url:http://10.20.120.173:8088}")
    private String fallbackBaseUrl;

    /** 直接配置的 base URL:若设置则跳过 Nacos 服务发现,直接用此地址(本地开发用) */
    @Value("${tdc.api.base-url:}")
    private String directBaseUrl;

    private final AtomicInteger counter = new AtomicInteger(0);

    public CenterDataServiceLocator(NamingService namingService) {
        this.namingService = namingService;
    }

    /**
     * 获取 center-data 的完整 base URL(含 context-path).
     * 格式:http://<ip>:<port><context-path>
     * 例如:http://172.31.128.218:8088/center-data
     *
     * @return base URL,永远非 null(Nacos 无实例时回退到 fallbackBaseUrl)
     */
    public String getBaseUrl() {
        // 本地开发:若直接配置了 base-url,跳过 Nacos 服务发现
        if (directBaseUrl != null && !directBaseUrl.isBlank()) {
            log.debug("使用直接配置的 base-url: {}", directBaseUrl);
            return directBaseUrl;
        }
        Instance instance = selectInstance();
        if (instance == null) {
            String url = fallbackBaseUrl + contextPath;
            log.debug("Nacos 无 center-data 实例,回退到: {}", url);
            return url;
        }
        return "http://" + instance.getIp() + ":" + instance.getPort() + contextPath;
    }

    /**
     * 从 Nacos 查询 center-data 健康实例并轮询选择一个.
     * 必须传 groupName=CENTER_SERVER_GROUP,因为 center-data 注册在该分组下,
     * 默认分组(DEFAULT_GROUP)查不到实例。
     * 只选 healthy=true 的实例;若全部不健康返回 null(由调用方回退)。
     */
    private Instance selectInstance() {
        try {
            List<Instance> instances = namingService.getAllInstances(centerDataServiceName, centerDataGroupName);
            if (instances.isEmpty()) {
                return null;
            }
            // 过滤健康实例
            List<Instance> healthy = instances.stream()
                .filter(Instance::isHealthy)
                .filter(Instance::isEnabled)
                .toList();
            if (healthy.isEmpty()) {
                log.warn("center-data 有 {} 个实例但无健康实例", instances.size());
                return null;
            }
            // 简单 round-robin
            int idx = Math.abs(counter.getAndIncrement()) % healthy.size();
            return healthy.get(idx);
        } catch (NacosException e) {
            log.warn("查询 center-data 实例失败: {}", e.getMessage());
            return null;
        }
    }
}
