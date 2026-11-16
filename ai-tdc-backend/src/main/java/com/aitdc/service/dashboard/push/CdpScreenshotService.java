package com.aitdc.service.dashboard.push;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * CDP 截图服务：启动本机/服务器 Chrome headless，经 DevTools 协议截取页面全页长图。
 *
 * <p>实现要点（均有 spike 实测依据）：</p>
 * <ul>
 *   <li>启动参数统一用 {@code --headless}：Chrome 132+ 上即新版无头，Chromium 86（服务器
 *       glibc 2.23 只能跑的版本）上为旧版无头，两端兼容，无需区分；</li>
 *   <li>全页截图不用 {@code Page.captureScreenshot#captureBeyondViewport}（Chromium 90 才有，
 *       服务器 Chromium 86 不支持），改用 {@code Emulation.setDeviceMetricsOverride} 把视口
 *       放大到页面真实尺寸后整屏截取，新旧版本通用；</li>
 *   <li>登录态注入：headless 浏览器先落前端根域写入临时 token 到 localStorage，再进看板
 *       详情页即以真实用户身份渲染（与飞书对话自造 token 同一 Redis token 空间）；</li>
 *   <li>渲染就绪靠轮询图表 canvas 与正文长度（与 spike 验证口径一致），比固定 sleep 可靠；</li>
 *   <li>零第三方依赖：JDK 内置 {@link HttpClient} 的 WebSocket + Jackson 组消息。</li>
 * </ul>
 *
 * <p>每次调用独立起一个 Chrome 进程，截图完成即销毁；异常路径
 * {@code destroyForcibly} 兜底，不留僵尸进程。</p>
 *
 * @author ai-tdc
 * @date 2026-11-13
 */
@Service
public class CdpScreenshotService {

    private static final Logger log = LoggerFactory.getLogger(CdpScreenshotService.class);

    /** 轮询看板渲染就绪的间隔（毫秒） */
    private static final long READY_POLL_INTERVAL_MS = 1000;

    /** 根页加载后等待 SPA 初始化的时长（毫秒）：太短 token 写入会落在未就绪的上下文里 */
    private static final long ROOT_PAGE_SETTLE_MS = 3000;

    /** 渲染就绪后等待图表动画画完的时长（毫秒） */
    private static final long CHART_ANIMATION_SETTLE_MS = 4000;

    /** 视口放大后等待回流/重绘的间隔（毫秒） */
    private static final long REFLOW_SETTLE_MS = 800;

    /** CDP 消息 JSON 组装/解析（自建实例：容器未提供 ObjectMapper bean，项目惯例为 static 自建） */
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    /** Chrome 可执行文件路径（本地 Windows Chrome / 服务器 Chromium 快照包） */
    @Value("${tdc.screenshot.chrome-path}")
    private String chromePath;

    /** 单次截图总超时（毫秒），覆盖启动+加载+渲染全流程 */
    @Value("${tdc.screenshot.timeout-ms:90000}")
    private long timeoutMs;

    /** 全页高度上限（像素）：防止超长页面在低内存服务器（3G）上撑爆显存/内存 */
    @Value("${tdc.screenshot.max-height:20000}")
    private int maxHeight;

    /** 最小视口宽度：看板网格按桌面布局设计，宽度不足会被压扁 */
    @Value("${tdc.screenshot.min-width:1440}")
    private int minWidth;

    /**
     * 以指定登录态截取目标页面全页长图。
     *
     * @param frontBaseUrl 前端站点根地址（如 http://localhost:8000），注入 token 的落点域
     * @param targetUrl    截图目标页完整 URL（快照页，渲染完成后置位 __snapshotReady）
     * @param token        临时登录 token（已写入 center-data Redis token 空间，截图完由调用方删除）
     * @return PNG 字节
     * @throws IllegalStateException 启动失败/加载超时/截图失败，消息面向运维可读
     */
    public byte[] screenshotDashboard(String frontBaseUrl, String targetUrl, String token) {
        Process chrome = null;
        try {
            long start = System.currentTimeMillis();
            Path userDataDir = Files.createTempDirectory("ai-tdc-shot");
            chrome = launchChrome(userDataDir);
            int port = waitForDevToolsPort(userDataDir);
            try (CdpSession session = openSession(port)) {
                byte[] png = session.captureDashboard(frontBaseUrl, targetUrl, token);
                log.info("[CdpScreenshot] 截图完成: 耗时 {}ms, {} KB", System.currentTimeMillis() - start,
                        png.length / 1024);
                return png;
            }
        } catch (Exception e) {
            log.error("[CdpScreenshot] 截图失败: targetUrl={}", targetUrl, e);
            throw new IllegalStateException("页面截图失败: " + e.getMessage(), e);
        } finally {
            if (chrome != null) {
                chrome.destroyForcibly();
            }
        }
    }

    /** 启动 Chrome headless 进程（CDP 端口 0 = 系统随机分配） */
    private Process launchChrome(Path userDataDir) throws IOException {
        return new ProcessBuilder(chromePath,
                "--headless", "--remote-debugging-port=0",
                "--user-data-dir=" + userDataDir,
                "--no-sandbox", "--disable-gpu", "--disable-dev-shm-usage",
                "--hide-scrollbars", "--window-size=" + minWidth + ",900",
                "about:blank")
                .redirectErrorStream(true)
                .start();
    }

    /** 轮询等待 Chrome 写出 DevToolsActivePort 文件并解析端口 */
    private int waitForDevToolsPort(Path userDataDir) throws InterruptedException {
        Path portFile = userDataDir.resolve("DevToolsActivePort");
        long deadline = System.currentTimeMillis() + 20000;
        while (System.currentTimeMillis() < deadline) {
            if (Files.exists(portFile)) {
                try {
                    return Integer.parseInt(Files.readAllLines(portFile).get(0).trim());
                } catch (IOException e) {
                    throw new IllegalStateException("读取 DevToolsActivePort 失败", e);
                }
            }
            Thread.sleep(200);
        }
        throw new IllegalStateException("Chrome 启动超时（20 秒未出现 DevToolsActivePort），检查 chrome-path 配置");
    }

    /** 建立 CDP WebSocket 会话（新建标签页 → 连接调试地址） */
    private CdpSession openSession(int port) throws Exception {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        String tabJson = http.send(java.net.http.HttpRequest.newBuilder()
                        .uri(URI.create("http://127.0.0.1:" + port + "/json/new?about:blank"))
                        .PUT(java.net.http.HttpRequest.BodyPublishers.noBody())
                        .build(), java.net.http.HttpResponse.BodyHandlers.ofString())
                .body();
        String wsUrl = OBJECT_MAPPER.readTree(tabJson).path("webSocketDebuggerUrl").asText();
        if (wsUrl.isBlank()) {
            throw new IllegalStateException("未获取到标签页调试地址: " + tabJson);
        }
        return new CdpSession(http, wsUrl);
    }

    /**
     * 单次 CDP 会话：命令按自增 id 匹配响应，事件直接丢弃。
     *
     * <p>JDK WebSocket 必须在收到消息后手动 {@code request(1)} 请求下一条，
     * 否则连接建立后收不到任何响应（spike 踩坑）。</p>
     */
    final class CdpSession implements WebSocket.Listener, AutoCloseable {

        private final WebSocket ws;
        private final Map<Integer, CompletableFuture<JsonNode>> pending = new ConcurrentHashMap<>();
        private final AtomicInteger nextId = new AtomicInteger(0);
        private final StringBuilder buffer = new StringBuilder();

        CdpSession(HttpClient http, String wsUrl) {
            this.ws = http.newWebSocketBuilder().buildAsync(URI.create(wsUrl), this).join();
            ws.request(1);
        }

        /** 发送 CDP 命令并等待结果（result 字段），异常/错误响应抛 IllegalStateException */
        JsonNode command(String method, JsonNode params, long timeoutMs) {
            int id = nextId.incrementAndGet();
            CompletableFuture<JsonNode> future = new CompletableFuture<>();
            pending.put(id, future);
            ObjectNode message = OBJECT_MAPPER.createObjectNode();
            message.put("id", id);
            message.put("method", method);
            message.set("params", params);
            try {
                ws.sendText(message.toString(), true).get(10, TimeUnit.SECONDS);
                JsonNode resp = future.get(timeoutMs, TimeUnit.MILLISECONDS);
                if (resp.has("error")) {
                    throw new IllegalStateException(method + " 返回错误: " + resp.path("error").toString());
                }
                return resp.path("result");
            } catch (IllegalStateException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(method + " 执行失败: " + e.getMessage(), e);
            } finally {
                pending.remove(id);
            }
        }

        /** 便捷入口：params 用 JSON 字符串构建 */
        JsonNode command(String method, String paramsJson, long timeoutMs) throws IOException {
            return command(method, OBJECT_MAPPER.readTree(paramsJson), timeoutMs);
        }

        /**
         * 登录态截图全流程：根域注入 token → 目标页 → 轮询就绪标记与高度稳定 → 视口放大 → 截图。
         */
        byte[] captureDashboard(String frontBaseUrl, String targetUrl, String token)
                throws IOException, InterruptedException {
            command("Page.enable", "{}", 10000);
            command("Runtime.enable", "{}", 10000);

            // localStorage 按 origin 隔离：先落前端根域写入 token（登录态），再进目标页
            command("Page.navigate", OBJECT_MAPPER.createObjectNode()
                    .put("url", frontBaseUrl).toString(), 30000);
            Thread.sleep(ROOT_PAGE_SETTLE_MS);
            command("Runtime.evaluate",
                    "{\"expression\":\"localStorage.setItem('token','" + token + "');'ok'\","
                            + "\"returnByValue\":true}", 10000);

            command("Page.navigate", OBJECT_MAPPER.createObjectNode()
                    .put("url", targetUrl).toString(), 30000);

            // 就绪标记：快照页在全部卡片取数渲染完成后置位 __snapshotReady（无加载中截屏）
            boolean ready = false;
            long deadline = System.currentTimeMillis() + timeoutMs;
            while (!ready && System.currentTimeMillis() < deadline) {
                Thread.sleep(READY_POLL_INTERVAL_MS);
                ready = evalBooleanSafe("!!(window.__snapshotReady)");
            }
            if (!ready) {
                throw new IllegalStateException("页面渲染等待超时（" + timeoutMs + "ms 内快照页未就绪）");
            }

            // 高度稳定确认：连续两次 scrollHeight 相同才进入截图（消除末次回流导致的截不全）
            long prevHeight = -1;
            for (int i = 0; i < 8 && System.currentTimeMillis() < deadline; i++) {
                Thread.sleep(READY_POLL_INTERVAL_MS);
                long height = evalNumberSafe("document.documentElement.scrollHeight");
                if (height > 0 && height == prevHeight) {
                    break;
                }
                prevHeight = height;
            }
            Thread.sleep(CHART_ANIMATION_SETTLE_MS);

            long width = evalNumber("Math.max(document.documentElement.scrollWidth," + minWidth + ")");
            long height = Math.min(
                    evalNumber("Math.max(document.documentElement.scrollHeight, document.documentElement.clientHeight)"),
                    maxHeight);
            command("Emulation.setDeviceMetricsOverride",
                    "{\"width\":" + width + ",\"height\":" + height
                            + ",\"deviceScaleFactor\":1,\"mobile\":false}", 10000);
            Thread.sleep(REFLOW_SETTLE_MS);
            command("Runtime.evaluate", "{\"expression\":\"window.scrollTo(0,0)\",\"returnByValue\":true}", 5000);

            JsonNode result = command("Page.captureScreenshot", "{\"format\":\"png\"}", 30000);
            return Base64.getDecoder().decode(result.path("data").asText());
        }

        /** 同 evalNumber，但页面导航中执行上下文被销毁时返回 -1（轮询容错） */
        private long evalNumberSafe(String expression) {
            try {
                return evalNumber(expression);
            } catch (Exception e) {
                return -1;
            }
        }

        /** 同 evalNumber，但表达式执行失败时返回 false（轮询容错） */
        private boolean evalBooleanSafe(String expression) {
            try {
                JsonNode result = command("Runtime.evaluate",
                        "{\"expression\":\"" + expression + "\",\"returnByValue\":true}", 5000);
                return result.path("result").path("value").asBoolean(false);
            } catch (Exception e) {
                return false;
            }
        }

        /** 执行 JS 表达式并解析数值返回值（页面导航中上下文销毁时返回 -1） */
        private long evalNumber(String expression) throws IOException {
            JsonNode result = command("Runtime.evaluate",
                    "{\"expression\":\"" + expression + "\",\"returnByValue\":true}", 10000);
            return result.path("result").path("value").asLong(-1);
        }

        @Override
        public java.util.concurrent.CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            buffer.append(data);
            if (last) {
                String message = buffer.toString();
                buffer.setLength(0);
                try {
                    JsonNode node = OBJECT_MAPPER.readTree(message);
                    if (node.has("id")) {
                        CompletableFuture<JsonNode> future = pending.get(node.path("id").asInt());
                        if (future != null) {
                            future.complete(node);
                        }
                    }
                    // 事件类消息（无 id）由快照页自身驱动,这里不消费
                } catch (IOException e) {
                    log.warn("[CdpScreenshot] CDP 消息解析失败: {}", e.getMessage());
                }
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public void close() {
            try {
                ws.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(3, TimeUnit.SECONDS);
            } catch (Exception ignored) {
                // 进程即将销毁,关闭失败无需处理
            }
        }
    }
}
