package com.aitdc.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * FastDFS 配置（照抄 center-data 的 FastdfsConfig）。
 *
 * <p>对应配置前缀 {@code fastdfs}。{@code fastdfs.domain} 是 FastDFS 集群
 * 前置的 HTTP 文件访问域名（如 {@code https://inside-fastdfs.taihe.com}），
 * 仅在"读"环节使用：把库里的相对存储路径（{@code /group1/M00/...}）
 * 拼成完整可访问 URL 后走 HTTP 下载。上传/删除走 tracker 私有协议
 * （{@code fdfs.tracker-list}），不使用该域名。</p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Component
@ConfigurationProperties(prefix = "fastdfs")
public class FastdfsConfig {

    /** FastDFS HTTP 访问域名（下载时与相对路径拼接） */
    private String domain;

    public String getDomain() {
        return domain;
    }

    public void setDomain(String domain) {
        this.domain = domain;
    }
}
