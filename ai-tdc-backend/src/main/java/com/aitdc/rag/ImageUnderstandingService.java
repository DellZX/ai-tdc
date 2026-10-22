package com.aitdc.rag;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Service;
import org.springframework.util.MimeTypeUtils;

import com.aitdc.dto.EmbeddedImage;

import jakarta.annotation.PreDestroy;

/**
 * 知识库文档内嵌图片的 VLM 转写服务：把图片内容转写成纯文字，供 RAG 分块向量化。
 *
 * <p>通过百炼 OpenAI 兼容端点调用视觉模型（默认 qwen-vl-max，与主模型共用同一把 key），
 * 单图一次调用；多图按配置并发数并行转写。单图失败不阻断整体，该图占位符回填失败说明文本。</p>
 *
 * <p>开关：{@code ai.tdc.rag.image-understanding.enabled=false} 时本 Bean 不注册，
 * 上传链路退化为纯文本解析（与历史行为一致）。</p>
 *
 * @author ai-tdc
 * @date 2026-10-10
 */
@Service
@ConditionalOnProperty(prefix = "ai.tdc.rag.image-understanding", name = "enabled", havingValue = "true")
public class ImageUnderstandingService {

    private static final Logger log = LoggerFactory.getLogger(ImageUnderstandingService.class);

    /**
     * 转写提示词：要求"完整文字化转写"而不是"描述图片"——
     * 数据图表还原成 Markdown 表格，流程图转步骤列表，文档截图全文转写。
     */
    private static final String TRANSCRIBE_PROMPT = """
            你将看到一张从文档中提取的图片。请把图片中的全部内容转写为纯文字，要求：
            1. 数据图表：先用一句话说明图表类型与主题，再用 Markdown 表格完整还原所有数据，最后给出 1-2 句关键结论；
            2. 流程图/架构图/组织图：用编号列表逐个描述节点与流转关系；
            3. 文档截图/照片/印章文件：完整转写其中出现的全部文字，保持原有层级与条目顺序；
            4. 只输出转写内容本身，禁止任何开场白、点评或"这张图显示了"之类的描述。
            """;

    /** 单图转写最大重试次数（不含首次），限流/瞬时错误重试。 */
    private static final int MAX_RETRIES = 2;

    /** 重试退避基数（毫秒），按 2^attempt 指数增长：2s/4s。 */
    private static final long RETRY_BACKOFF_BASE_MS = 2000;

    /** 单图描述最大字符数：超长截断，防止 VLM 长输出稀释分块语义。 */
    private static final int MAX_DESC_CHARS = 3000;

    /** 转写失败时回填的占位文本（检索到该块可提示用户原图无法解析）。 */
    public static final String FAILED_DESCRIPTION = "【图片内容解析失败】";

    private final ChatClient chatClient;
    private final String model;
    private final ThreadPoolExecutor executor;
    private final AtomicInteger threadSeq = new AtomicInteger();

    public ImageUnderstandingService(ChatClient.Builder chatClientBuilder,
                                     @org.springframework.beans.factory.annotation.Value("${ai.tdc.rag.image-understanding.model:qwen3-vl-plus}") String model,
                                     @org.springframework.beans.factory.annotation.Value("${ai.tdc.rag.image-understanding.concurrency:4}") int concurrency) {
        this.chatClient = chatClientBuilder.build();
        this.model = model;
        // 固定大小线程池（核心=最大），核心线程允许超时回收，避免常驻占用
        this.executor = new ThreadPoolExecutor(concurrency, concurrency,
                60L, TimeUnit.SECONDS, new LinkedBlockingQueue<>(),
                r -> {
                    Thread thread = new Thread(r, "rag-image-understand-" + threadSeq.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                });
        this.executor.allowCoreThreadTimeOut(true);
        log.info("[RAG] 图片转写服务已启用: model={}, concurrency={}", model, concurrency);
    }

    /**
     * 并发转写全部图片，返回与输入一一对应的描述列表。
     *
     * <p>整体耗时 ≈ 最慢一张图的耗时（并发执行）；单图失败占位，不影响其他图片。</p>
     *
     * @param images 解析层提取出的图片列表（可能为空）
     * @return 与输入同长度、同顺序的转写文本列表
     */
    public List<String> transcribeAll(List<EmbeddedImage> images) {
        if (images == null || images.isEmpty()) {
            return List.of();
        }
        List<Future<String>> futures = new ArrayList<>(images.size());
        for (EmbeddedImage image : images) {
            futures.add(executor.submit(() -> transcribe(image)));
        }
        List<String> result = new ArrayList<>(futures.size());
        for (Future<String> future : futures) {
            try {
                result.add(future.get());
            } catch (Exception e) {
                // 单图转写任务异常按失败占位处理，保证结果与输入一一对应
                log.warn("[RAG] 图片转写任务等待失败: {}", e.getMessage());
                result.add(FAILED_DESCRIPTION);
            }
        }
        return result;
    }

    /**
     * 整页 PNG 转写（PDF 表格 VLM 兜底入口）：把整页渲染出的 PNG 转写为文字。
     *
     * <p>供无线表格页/扫描页兜底使用：与单图转写共用重试与截断逻辑，
     * 转写失败返回失败占位文本，由调用方决定是否采用（失败保持原文本，不阻断导入）。</p>
     *
     * @param pagePng 整页渲染出的 PNG 字节
     * @return 转写文本
     */
    public String transcribePagePng(byte[] pagePng) {
        return transcribe(new EmbeddedImage(pagePng, "image/png"));
    }

    /**
     * 单图转写：最多重试 {@value MAX_RETRIES} 次，全失败返回失败占位文本。
     */
    private String transcribe(EmbeddedImage image) {
        Exception lastError = null;
        for (int attempt = 0; attempt <= MAX_RETRIES; attempt++) {
            try {
                // 对齐 ChatApplicationService.applyModelOptions 的已验证写法：
                // 显式 Builder 变量 + 语句式构建（builder 链式内联传 options() 会触发 2.0.1 泛型推断失败）
                OpenAiChatOptions.Builder options = OpenAiChatOptions.builder();
                options.model(model);
                String content = chatClient.prompt()
                        .options(options)
                        .user(u -> u.text(TRANSCRIBE_PROMPT)
                                // 注意:Spring Framework 7 起 MimeType(String) 单参构造器把整串当 type(subtype 固定"*"),
                                // 传"image/png"会抛 Invalid token character '/',必须用 parseMimeType 解析完整 MIME 串
                                .media(MimeTypeUtils.parseMimeType(image.mimeType()), new ByteArrayResource(image.data())))
                        .call()
                        .content();
                if (content == null || content.isBlank()) {
                    throw new IllegalStateException("VLM 返回空内容");
                }
                return truncate(content.trim());
            } catch (Exception e) {
                lastError = e;
                log.warn("[RAG] 图片转写失败(mime={}, size={}字节, 第{}次): {}",
                        image.mimeType(), image.data().length, attempt + 1, e.getMessage());
                if (attempt < MAX_RETRIES) {
                    sleepBeforeRetry(attempt);
                }
            }
        }
        log.warn("[RAG] 图片转写重试耗尽, 放弃: mime={}, 最后错误={}", image.mimeType(),
                lastError == null ? "unknown" : lastError.getMessage());
        return FAILED_DESCRIPTION;
    }

    /** 超长描述截断，超出部分对检索意义很小且会稀释分块。 */
    private static String truncate(String content) {
        return content.length() <= MAX_DESC_CHARS ? content : content.substring(0, MAX_DESC_CHARS) + "…（已截断）";
    }

    /** 重试前指数退避等待，中断时恢复中断标记。 */
    private static void sleepBeforeRetry(int attempt) {
        try {
            Thread.sleep(RETRY_BACKOFF_BASE_MS << attempt);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdown();
    }
}
