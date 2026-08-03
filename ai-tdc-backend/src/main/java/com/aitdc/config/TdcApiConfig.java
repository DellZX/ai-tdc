package com.aitdc.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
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

    @Bean
    public RestClient tdcRestClient() {
        // 不设 baseUrl,URL 在调用时动态拼接
        return RestClient.builder().build();
    }
}
