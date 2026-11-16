package com.aitdc.service.dashboard.push;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 免登录快照签名服务：为看板快照页生成带过期时间的 HMAC-SHA256 签名 URL。
 *
 * <p>快照页供定时推送的 headless Chrome 渲染取数，无登录态；签名 = HMAC(secret,
 * "{dashboardId}:{expireAt}")，验证时按 id+exp 重新计算后恒时比较。防伪造、防越权
 * （拿到签名也只能看指定看板）、防长期扩散（默认 1 小时过期）。</p>
 *
 * @author ai-tdc
 * @date 2026-11-13
 */
@Service
public class SnapshotUrlService {

    /** 快照 URL 有效期（秒） */
    private static final long SNAPSHOT_TTL_SECONDS = 3600;

    /** 前端站点根地址（本地 http://localhost:8000 / 线上 nginx 域名） */
    @Value("${tdc.push.front-base-url}")
    private String frontBaseUrl;

    /** 签名密钥（本地与服务器须一致；服务器部署时通过外部配置覆盖） */
    @Value("${tdc.push.snapshot-secret}")
    private String secret;

    /** 暴露前端站点根地址（截图链路注入登录态前须先落在目标域根页） */
    public String getFrontBaseUrl() {
        return frontBaseUrl;
    }

    /** 生成看板快照页免登录 URL（带 exp + sig） */
    public String buildSnapshotUrl(long dashboardId) {
        long expireAt = Instant.now().getEpochSecond() + SNAPSHOT_TTL_SECONDS;
        return frontBaseUrl + "/ai/tdc/dashboard/" + dashboardId + "/snapshot"
                + "?exp=" + expireAt + "&sig=" + sign(dashboardId, expireAt);
    }

    /** 生成看板正常页 URL（推送卡片"查看看板"按钮跳转用） */
    public String buildDashboardUrl(long dashboardId) {
        return frontBaseUrl + "/ai/tdc/dashboard/" + dashboardId;
    }

    /** 校验快照 URL 签名与有效期，不通过直接抛业务异常（由看板域异常处理器转 JSON） */
    public void verify(long dashboardId, String expireAt, String sig) {
        if (expireAt == null || sig == null || expireAt.isBlank() || sig.isBlank()) {
            throw new IllegalArgumentException("快照签名参数缺失");
        }
        long expire;
        try {
            expire = Long.parseLong(expireAt);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("快照过期时间格式非法");
        }
        if (expire < Instant.now().getEpochSecond()) {
            throw new IllegalArgumentException("快照链接已过期");
        }
        if (!MessageDigest.isEqual(sign(dashboardId, expire).getBytes(StandardCharsets.UTF_8),
                sig.getBytes(StandardCharsets.UTF_8))) {
            throw new IllegalArgumentException("快照签名校验失败");
        }
    }

    /** HMAC-SHA256 签名（hex 小写） */
    private String sign(long dashboardId, long expireAt) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal((dashboardId + ":" + expireAt).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new IllegalStateException("生成快照签名失败", e);
        }
    }
}
