package com.aitdc.config;

import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * 飞书集成配置。
 *
 * <p>与 center-data 的 feishu 配置保持一致,用于:</p>
 * <ul>
 *   <li>Skill 任务完成后推送结果到用户飞书</li>
 *   <li>消息通知</li>
 * </ul>
 *
 * @author ai-tdc
 * @date 2026-07-14
 */
@Configuration
@ConfigurationProperties(prefix = "feishu")
public class FeishuConfig {

    private String appId;
    private String appSecret;
    private String rootFolderToken;
    private String notifyEmail;
    private String baseUrl = "https://open.feishu.cn";
    private Map<String, String> templateIdMap;
    /** 多维表格配置（需求单写入目标） */
    private Bitable bitable = new Bitable();

    /**
     * 飞书多维表格配置。
     *
     * <p>需求/缺陷提交（submit_requirement 工具）的落表目标；
     * 未配置时需求提交工具返回引导性错误，不影响其他飞书能力。</p>
     */
    public static class Bitable {
        /** 需求单多维表格 app_token */
        private String requirementAppToken;
        /** 需求单多维表格 table_id */
        private String requirementTableId;

        public String getRequirementAppToken() {
            return requirementAppToken;
        }

        public void setRequirementAppToken(String requirementAppToken) {
            this.requirementAppToken = requirementAppToken;
        }

        public String getRequirementTableId() {
            return requirementTableId;
        }

        public void setRequirementTableId(String requirementTableId) {
            this.requirementTableId = requirementTableId;
        }
    }

    @Bean("feishuRestClient")
    public RestClient feishuRestClient() {
        return RestClient.builder()
            .baseUrl(baseUrl)
            .build();
    }

    public String getAppId() {
        return appId;
    }

    public void setAppId(String appId) {
        this.appId = appId;
    }

    public String getAppSecret() {
        return appSecret;
    }

    public void setAppSecret(String appSecret) {
        this.appSecret = appSecret;
    }

    public String getRootFolderToken() {
        return rootFolderToken;
    }

    public void setRootFolderToken(String rootFolderToken) {
        this.rootFolderToken = rootFolderToken;
    }

    public String getNotifyEmail() {
        return notifyEmail;
    }

    public void setNotifyEmail(String notifyEmail) {
        this.notifyEmail = notifyEmail;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public Map<String, String> getTemplateIdMap() {
        return templateIdMap;
    }

    public void setTemplateIdMap(Map<String, String> templateIdMap) {
        this.templateIdMap = templateIdMap;
    }

    public Bitable getBitable() {
        return bitable;
    }

    public void setBitable(Bitable bitable) {
        this.bitable = bitable;
    }
}
