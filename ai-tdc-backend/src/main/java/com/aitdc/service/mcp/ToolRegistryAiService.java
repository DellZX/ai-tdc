package com.aitdc.service.mcp;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.aitdc.dto.ApiEndpointMetadata;
import com.aitdc.dto.ApiParamMetadata;
import com.aitdc.dto.ToolRegistryEntry;
import com.aitdc.model.HttpMethod;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 工具注册中心 AI 生成服务：用大模型为动态工具生成检索元数据。
 *
 * <p>大模型检索工具主要靠关键词与语义向量，人工为 640+ 接口逐条写 keywords/param_desc
 * 不现实，因此由 LLM 基于工具名/路径/原描述 + center-data 反射参数元数据批量生成：
 * <ul>
 *   <li><b>description</b>：面向数据分析师的提问语言重写（原 backend_api 描述偏开发者视角）</li>
 *   <li><b>keywords</b>：用户语言触发词（检索词法与向量文本的主要命中面）</li>
 *   <li><b>param_desc</b>：仅基于反射元数据的真实参数生成中文描述，禁止编造参数名</li>
 * </ul>
 * 生成结果 source 置 'ai'：自动同步不覆盖（与 manual 同级保护），人工可随时在管理页覆盖。</p>
 *
 * <p>触发时机：定时同步每轮限量补全（新接口最迟下个整点生效）+ 管理页手动单条/批量。
 * 后台线程无用户 token，反射元数据经 TdcApiClient 的系统级 token 回退拉取。</p>
 *
 * @author ai-tdc
 * @date 2026-10-10
 */
@Service
public class ToolRegistryAiService {

    private static final Logger log = LoggerFactory.getLogger(ToolRegistryAiService.class);

    private final ChatClient chatClient;
    private final ToolRegistryStore registryStore;
    private final ApiMetadataService apiMetadataService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** AI 生成并发线程数：单条生成按 id 独立回写、无共享可变状态，并发仅受 LLM 服务限流约束 */
    private static final int AI_GENERATE_THREADS = 8;

    /** LLM 请求级超时：与自省总结同源配置，避免裸 chatClient 回退 60s 掐断长调用 */
    private final Duration openaiTimeout;

    public ToolRegistryAiService(ChatClient chatClient,
                                 ToolRegistryStore registryStore,
                                 ApiMetadataService apiMetadataService,
                                 @Value("${spring.ai.openai.timeout:3600s}") Duration openaiTimeout) {
        this.chatClient = chatClient;
        this.registryStore = registryStore;
        this.apiMetadataService = apiMetadataService;
        this.openaiTimeout = openaiTimeout;
    }

    /**
     * 批量补全缺失条目（keywords 或 param_desc 为空的启用动态工具），返回成功生成条数。
     * 单条失败只告警继续，不中断整批。
     */
    public Map<String, Object> generateMissing(int limit) {
        // 多拉 3 倍候选：真无参条目的 param_desc='{}' 是合法终态，在 Java 层过滤跳过，
        // 避免它们占满扫描名额反复空转（LLM 每次重生成仍输出 {}，永不出池）
        List<ToolRegistryEntry> candidates = registryStore.listEnabledMissingAi(limit * 3);
        List<ToolRegistryEntry> entries = new ArrayList<>();
        for (ToolRegistryEntry candidate : candidates) {
            if (entries.size() >= limit) {
                break;
            }
            // 仅「keywords 已补齐 + param_desc 合法终态」才跳过；keywords 仍为空的必须进生成队列
            if (candidate.getKeywords() != null && !candidate.getKeywords().isBlank()
                    && isParamDescTerminal(candidate)) {
                continue;
            }
            entries.add(candidate);
        }
        int success = 0;
        int failed = 0;
        // 单条生成按 id 独立回写（buildPrompt 纯函数、chatClient/objectMapper 线程安全、无共享可变状态），
        // 固定线程池并发仅受 LLM 服务限流约束；单条失败已捕获继续，不拖垮整批
        ExecutorService pool = Executors.newFixedThreadPool(
                Math.max(1, Math.min(AI_GENERATE_THREADS, entries.size())));
        try {
            List<Future<Boolean>> futures = new ArrayList<>(entries.size());
            for (ToolRegistryEntry entry : entries) {
                futures.add(pool.submit(() -> generateSingle(entry)));
            }
            for (Future<Boolean> future : futures) {
                if (future.get()) {
                    success++;
                } else {
                    failed++;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException e) {
            // generateSingle 内部已捕获业务异常，此处仅防御 Future 包装的意外异常，计为失败
            failed++;
        } finally {
            pool.shutdown();
        }
        return Map.of("scanned", entries.size(), "generated", success, "failed", failed);
    }

    /** 单条生成入口（管理页按钮用），返回是否成功 */
    public boolean generateById(Integer id) {
        ToolRegistryEntry entry = registryStore.findById(id);
        if (entry == null) {
            throw new IllegalStateException("注册条目不存在: id=" + id);
        }
        return generateSingle(entry);
    }

    /** 生成并回写单条：prompt 组装 → LLM → JSON 解析 → updateAiGenerated；质量不合格自动带强化指令重试一次 */
    private boolean generateSingle(ToolRegistryEntry entry) {
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                String prompt = buildPrompt(entry);
                if (attempt > 0) {
                    // 第二次尝试追加强化指令：上一轮大概率照抄了英文原文
                    prompt = prompt + "\n\n再次强调：上一次输出不合格。description 与 keywords 必须用中文重新编写，"
                            + "禁止照抄原始描述（含英文原文），业务专有名词（TME/DMH/秀动等）可保留。";
                }
                String content = chatClient.prompt().user(prompt)
                    .options(OpenAiChatOptions.builder().timeout(openaiTimeout))
                    .call().content();
                JsonNode node = objectMapper.readTree(stripCodeFence(content));

                String description = node.path("description").asText("");

                // keywords 兼容数组/字符串两种 LLM 输出格式（数组直接 asText 会得到空串导致批量写空）
                JsonNode kwNode = node.path("keywords");
                String keywords;
                if (kwNode.isArray()) {
                    List<String> kwParts = new ArrayList<>();
                    kwNode.forEach(n -> kwParts.add(n.asText()));
                    keywords = String.join(" ", kwParts);
                } else {
                    keywords = kwNode.asText("");
                }

                // 兜底：keywords 仍为空时用 description 顶上，保证终态非空（打破缺失池反复空转）
                if (keywords.isBlank()) {
                    keywords = description;
                }

                Map<String, String> paramDesc = new HashMap<>();
                JsonNode paramNode = node.path("param_desc");
                if (paramNode.isObject()) {
                    paramNode.fields().forEachRemaining(field ->
                        paramDesc.put(field.getKey(), field.getValue().asText()));
                } else if (paramNode.isTextual()) {
                    // 兼容 param_desc 被输出成 JSON 字符串的情况，二次解析
                    JsonNode inner = objectMapper.readTree(paramNode.asText());
                    if (inner.isObject()) {
                        inner.fields().forEachRemaining(field ->
                            paramDesc.put(field.getKey(), field.getValue().asText()));
                    }
                }

                // 确定性兜底：反射有参但 LLM 输出空 param_desc 时，直接用反射元数据拼装，
                // 不依赖 LLM 重试（参数名/类型/描述均来自真实元数据，零编造）
                if (paramDesc.isEmpty()) {
                    paramDesc.putAll(buildParamDescFromMeta(entry));
                }

                // 反射确认无参的接口强制 param_desc='{}'：无参接口可能被 LLM 编造出参数，直接清空保证终态
                if (resolveParams(entry).isEmpty()) {
                    paramDesc.clear();
                }

                // 质量校验：description 为空、或中文字符占比过低（照抄英文原文特征）均视为不合格，
                // 不回写进入下一轮重试，避免英文描述污染检索
                long chineseCount = description.chars().filter(c -> c >= 0x4E00 && c <= 0x9FFF).count();
                long letterCount = description.chars()
                        .filter(c -> (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')).count();
                if (description.isBlank() || (letterCount > 0 && chineseCount * 4 < letterCount)) {
                    if (attempt == 0) {
                        log.warn("[ToolRegistryAi] 生成结果质量不合格（空/照抄英文），带强化指令重试: {}", entry.getId());
                        continue;
                    }
                    // 第二轮仍不合格：回写原值出池（keywords=原描述保证非空），避免无限重扫烧 token
                    String fallbackDesc = entry.getDescription() == null || entry.getDescription().isBlank()
                            ? entry.getToolName() : entry.getDescription();
                    log.warn("[ToolRegistryAi] 两轮生成均不合格，回写原值出池: {}", entry.getId());
                    registryStore.updateAiGenerated(entry.getId(), fallbackDesc, fallbackDesc, paramDesc);
                    return true;
                }
                registryStore.updateAiGenerated(entry.getId(), description, keywords, paramDesc);
                return true;
            } catch (Exception e) {
                log.warn("[ToolRegistryAi] 生成失败 ({}): {}", entry.getId(), e.getMessage());
                // 异常落入下一轮重试，最后一轮失败后自然返回 false
            }
        }
        return false;
    }

    /** 组装生成 prompt：素材 = 工具名/方法/路径/原描述 + 反射参数元数据 */
    private String buildPrompt(ToolRegistryEntry entry) {
        StringBuilder sb = new StringBuilder();
        sb.append("""
                你是 TDC 数据平台的接口文档工程师，为后端接口生成的检索元数据将用于 AI 助手挑选工具。
                请根据以下信息生成工具元数据，输出纯 JSON（禁止 markdown 代码块），结构：
                {"description": "...", "keywords": "...", "param_desc": {}}

                要求：
                1. description：一句话说清接口用途与能解决的业务问题，站在数据分析师提问视角
                   （如"查询秀动演出的想看人数趋势"），50-150 字，自然融入用户会说的中文关键词。
                2. keywords：空格分隔的 5-10 个检索关键词，用户语言（中文业务词为主，可含英文缩写如 TME/DMH），
                   禁止"查询/接口/数据"这类泛词。
                3. param_desc：只允许使用下方"可用参数"中列出的真实参数名（禁止编造），
                   值为"含义+类型/单位+取值示例"的中文描述；接口无参数时输出 {}。
                   枚举/ID 类参数（如 *_id、type、status、period 等）禁止编造"数字=名称"的
                   取值映射（如"1=QQ音乐"）；反射元数据未给出明确枚举值时，只写参数含义，
                   并注明取值来源——有字典接口的写"合法取值先调用对应字典/列表接口获取"，
                   有权威对照表的写"完整取值见企业知识库对照表"，绝不虚构数字与名称的对应关系。
                4. 语言铁律：description 与 keywords 必须用中文编写（业务专有名词/系统缩写如
                   TME、DMH、秀动可保留英文），原始描述即使是英文也必须翻译重写为
                   面向数据分析师的中文，禁止照抄原始描述原文输出。

                """);
        sb.append("工具名：").append(entry.getToolName()).append('\n');
        sb.append("HTTP 方法：").append(entry.getHttpMethod()).append('\n');
        sb.append("接口路径：").append(entry.getPath()).append('\n');
        sb.append("原始描述：")
            .append(entry.getDescription() == null || entry.getDescription().isBlank()
                ? "（无）" : entry.getDescription())
            .append('\n');
        sb.append("可用参数：\n").append(buildParamText(entry));
        return sb.toString();
    }

    /** 反射参数元数据文本（path 参数标注；无元数据时提示无参数清单） */
    private String buildParamText(ToolRegistryEntry entry) {
        List<ApiParamMetadata> params = resolveParams(entry);
        if (params.isEmpty()) {
            return "- （无参数清单，param_desc 输出 {}）";
        }
        StringBuilder sb = new StringBuilder();
        for (ApiParamMetadata param : params) {
            sb.append("- ").append(param.name())
                .append("（").append(param.type()).append(param.required() ? ", 必填" : "").append('）');
            if (param.description() != null && !param.description().isBlank()) {
                sb.append(": ").append(param.description());
            }
            if ("path".equals(param.in())) {
                sb.append(" [路径参数]");
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    /** param_desc='{}' 是否已属合法终态：反射确认无参（或查不到元数据）时无需再生成 */
    private boolean isParamDescTerminal(ToolRegistryEntry entry) {
        if (entry.getParamDescJson() == null || !"{}".equals(entry.getParamDescJson().trim())) {
            return false;
        }
        return resolveParams(entry).isEmpty();
    }

    /** 反射元数据确定性拼装 param_desc：参数名 → "描述（类型，必填）"，零 LLM 参与 */
    private Map<String, String> buildParamDescFromMeta(ToolRegistryEntry entry) {
        Map<String, String> result = new HashMap<>();
        for (ApiParamMetadata param : resolveParams(entry)) {
            StringBuilder desc = new StringBuilder();
            if (param.description() != null && !param.description().isBlank()) {
                desc.append(param.description());
            }
            desc.append("（").append(param.type()).append(param.required() ? "，必填" : "，选填").append('）');
            if ("path".equals(param.in())) {
                desc.append("[路径参数]");
            }
            result.put(param.name(), desc.toString());
        }
        return result;
    }

    /** 按 path + method 匹配 center-data 反射元数据；未命中返回空列表 */
    private List<ApiParamMetadata> resolveParams(ToolRegistryEntry entry) {
        try {
            HttpMethod method = HttpMethod.valueOf(entry.getHttpMethod());
            ApiEndpointMetadata metadata = apiMetadataService.findEndpoint(entry.getPath(), method);
            return metadata == null || metadata.params() == null ? List.of() : metadata.params();
        } catch (Exception e) {
            return List.of();
        }
    }

    /** 剥离 markdown 代码围栏（模型偶发输出 ```json 包裹） */
    private String stripCodeFence(String text) {
        if (text == null) {
            return "";
        }
        String trimmed = text.trim();
        if (trimmed.startsWith("```")) {
            int firstLineEnd = trimmed.indexOf('\n');
            if (firstLineEnd > 0) {
                trimmed = trimmed.substring(firstLineEnd + 1);
            }
            int fenceEnd = trimmed.lastIndexOf("```");
            if (fenceEnd > 0) {
                trimmed = trimmed.substring(0, fenceEnd);
            }
        }
        return trimmed.trim();
    }
}
