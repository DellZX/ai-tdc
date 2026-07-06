package com.aitdc.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * Configuration for TDC backend API client.
 * Creates a RestClient bean with the TDC backend base URL.
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Configuration
public class TdcApiConfig {

    @Value("${tdc.api.base-url:http://localhost:8080/center-data}")
    private String baseUrl;

    @Bean
    public RestClient tdcRestClient() {
        return RestClient.builder()
            .baseUrl(baseUrl)
            .build();
    }
}
