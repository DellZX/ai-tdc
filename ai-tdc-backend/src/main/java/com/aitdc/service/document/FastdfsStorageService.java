package com.aitdc.service.document;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;

import org.springframework.stereotype.Service;

import com.aitdc.config.FastdfsConfig;
import com.github.tobato.fastdfs.domain.fdfs.StorePath;
import com.github.tobato.fastdfs.service.FastFileStorageClient;

/**
 * FastDFS 存储服务：封装 AI 生成文档附件的上传/下载/删除。
 *
 * <p>与 center-data 保持一致的实现方式：
 * 上传/删除走 tracker 私有协议（{@code fdfs.tracker-list}），
 * 下载走 {@code fastdfs.domain + 相对路径} 的 HTTP 拉流
 * （对齐 center-data 的 DashiTrackLinkValidUpdateUserTaskExecutorImpl 下载模式）。</p>
 *
 * <p>路径约定：全路径形如 {@code /group1/M00/xx/xx.docx}（不含域名），
 * 数据库只存相对路径，展示/下载时按需拼 domain。</p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Service
public class FastdfsStorageService {

    private final FastFileStorageClient storageClient;
    private final FastdfsConfig fastdfsConfig;

    public FastdfsStorageService(FastFileStorageClient storageClient, FastdfsConfig fastdfsConfig) {
        this.storageClient = storageClient;
        this.fastdfsConfig = fastdfsConfig;
    }

    /**
     * 上传文件字节到 FastDFS。
     *
     * @param bytes    文件内容
     * @param extName  扩展名（docx/xlsx/pdf，不带点）
     * @return 存储全路径 {@code /group1/M00/...}（不含域名）
     */
    public String upload(byte[] bytes, String extName) {
        StorePath storePath = storageClient.uploadFile(
                "", new ByteArrayInputStream(bytes), (long) bytes.length, extName);
        return "/" + storePath.getFullPath();
    }

    /**
     * 从 FastDFS 下载文件内容。
     *
     * <p>与 center-data 一致：通过 HTTP 网关域名（{@code fastdfs.domain}）
     * 拼完整 URL 后拉流，不走 storageClient 协议下载。</p>
     *
     * @param fullPath 存储全路径 {@code /group1/M00/...}
     * @return 文件字节
     */
    public byte[] download(String fullPath) {
        String downloadUrl = buildDownloadUrl(fullPath);
        try (InputStream inputStream = new URL(downloadUrl).openStream()) {
            return inputStream.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException("FastDFS 文件下载失败: " + downloadUrl, e);
        }
    }

    /**
     * 打开 FastDFS 文件的下载流（流式代理转发用）。
     *
     * <p>大附件下载不再全量读入内存：调用方负责关闭返回的流
     * （Spring MVC 写完 ResponseEntity 后自动关闭 InputStreamResource）。</p>
     *
     * @param fullPath 存储全路径 {@code /group1/M00/...}
     * @return 文件输入流（调用方负责关闭）
     */
    public InputStream downloadStream(String fullPath) {
        String downloadUrl = buildDownloadUrl(fullPath);
        try {
            return new URL(downloadUrl).openStream();
        } catch (IOException e) {
            throw new IllegalStateException("FastDFS 文件下载失败: " + downloadUrl, e);
        }
    }

    /**
     * 删除 FastDFS 上的文件（清理超期附件时调用）。
     *
     * @param fullPath 存储全路径 {@code /group1/M00/...}
     */
    public void delete(String fullPath) {
        String[] parts = splitPath(fullPath);
        storageClient.deleteFile(parts[0], parts[1]);
    }

    /**
     * 拼接完整下载 URL：domain + 相对路径。
     * 处理 domain 尾斜杠与路径前导斜杠的重复/缺失（对齐 center-data 的 buildFileUrl）。
     */
    private String buildDownloadUrl(String fullPath) {
        String domain = fastdfsConfig.getDomain();
        if (domain == null || domain.isBlank()) {
            throw new IllegalStateException("fastdfs.domain 未配置，无法下载文件");
        }

        String normalizedPath = fullPath.startsWith("/") ? fullPath : "/" + fullPath;
        if (domain.endsWith("/")) {
            return domain + normalizedPath.substring(1);
        }
        return domain + normalizedPath;
    }

    /** 拆分全路径为 [groupName, path]："/group1/M00/xx" -> ["group1", "M00/xx"] */
    private String[] splitPath(String fullPath) {
        String trimmed = fullPath == null ? "" : fullPath.replaceFirst("^/+", "");
        String[] arr = trimmed.split("/", 2);
        if (arr.length != 2 || arr[0].isEmpty() || arr[1].isEmpty()) {
            throw new IllegalArgumentException("非法的 FastDFS 路径: " + fullPath);
        }
        return arr;
    }
}
