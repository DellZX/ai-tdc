package com.aitdc.config;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Configuration for TDC backend API client.
 *
 * <p>RestClient 不再固定 baseUrl,改由 TdcApiClient 在每次请求时通过
 * CenterDataServiceLocator 动态拼接 URL(从 Nacos 服务发现获取 center-data 实例)。
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Configuration
public class TdcApiConfig {

    /** 连接超时:center-data 为内网服务,建连应很快 */
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);

    /**
     * 读取超时 60 秒。
     *
     * <p>必须显式指定 HTTP 实现与读超时,不能依赖默认值:Spring Framework 7 的
     * RestClient.builder() 会按 classpath 自动挑选 ClientHttpRequestFactory,
     * 本项目因引入 HtmlUnit(爬网页)带进了 jetty-client,于是选中
     * {@code JettyClientHttpRequestFactory},而它构造函数里硬编码默认读超时
     * 仅 10 秒;center-data 的榜单/历史数据接口实测需要 6~18 秒,
     * 会被提前掐断并报 {@code I/O error ... Request timed out}。</p>
     */
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(60);

    @Bean
    public RestClient tdcRestClient() {
        // 固定使用 JDK HttpClient,避免随 classpath 变化选到别的实现带来隐性默认超时
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
        requestFactory.setReadTimeout(READ_TIMEOUT);

        // 不设 baseUrl,URL 在调用时动态拼接
        return RestClient.builder().requestFactory(requestFactory).build();
    }
}
