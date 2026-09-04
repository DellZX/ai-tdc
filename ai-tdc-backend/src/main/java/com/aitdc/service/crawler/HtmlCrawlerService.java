package com.aitdc.service.crawler;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import org.htmlunit.BrowserVersion;
import org.htmlunit.WebClient;
import org.htmlunit.html.HtmlPage;

/**
 * 通用网页抓取服务（基于 HtmlUnit 无头浏览器）。
 *
 * <p>支持抓取 JS 动态渲染的页面，返回归一化后的正文文本，供上层工具交给 AI 提炼或入库。
 * 单次返回的文本有长度上限，避免撑爆工具调用上下文。</p>
 *
 * @author ai-tdc
 * @date 2026-09-04
 */
@Service
public class HtmlCrawlerService {

    private static final Logger log = LoggerFactory.getLogger(HtmlCrawlerService.class);

    /** 单次抓取返回的正文文本长度上限。 */
    private static final int MAX_TEXT_LENGTH = 60000;
    /** 页面加载超时（毫秒）。 */
    private static final int TIMEOUT_MS = 15000;

    /**
     * 抓取指定 URL 的页面并返回归一化正文文本。
     *
     * @param url 目标 URL，仅支持 http/https
     * @return 页面正文文本（超长截断）
     * @throws IllegalArgumentException URL 非法或非 http/https 时抛出
     */
    public String fetchText(String url) {
        if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) {
            throw new IllegalArgumentException("仅支持抓取 http/https 链接，当前 URL 非法：" + url);
        }

        // 无头浏览器配置：启用 JS 以便渲染动态页面，关闭 CSS 减负
        try (WebClient webClient = new WebClient(BrowserVersion.CHROME)) {
            webClient.getOptions().setJavaScriptEnabled(true);
            webClient.getOptions().setCssEnabled(false);
            webClient.getOptions().setThrowExceptionOnFailingStatusCode(false);
            webClient.getOptions().setThrowExceptionOnScriptError(false);
            webClient.getOptions().setTimeout(TIMEOUT_MS);

            log.info("crawler fetch start, url={}", url);
            HtmlPage page = webClient.getPage(url);
            String text = page.asNormalizedText();
            log.info("crawler fetch done, url={}, length={}", url, text.length());

            return truncate(text);
        } catch (Exception e) {
            log.warn("crawler fetch failed, url={}, error={}", url, e.getMessage());
            throw new IllegalStateException("抓取页面失败：" + e.getMessage(), e);
        }
    }

    /** 截断超长文本以控制工具调用体量。 */
    private String truncate(String text) {
        if (text == null) {
            return "";
        }
        if (text.length() <= MAX_TEXT_LENGTH) {
            return text;
        }
        return text.substring(0, MAX_TEXT_LENGTH) + "\n...[内容过长已截断]";
    }
}