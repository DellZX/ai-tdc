package com.aitdc.service.chat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.aitdc.vo.ChatModelVo;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/**
 * 模型目录服务（阿里云百炼单源）。
 *
 * <p>动态拉取百炼 {@code GET {base-url}/models}（约 250+ 个模型），经三层筛选后
 * 输出五家厂商各最新 1-2 个对话模型（共约 10 个）：</p>
 * <ol>
 *   <li>厂家白名单：deepseek / qwen / glm / kimi / MiniMax 五组前缀正则；</li>
 *   <li>关键词黑名单：剔除向量/视觉/语音/翻译/代码等专用模型、日期快照、
 *       参数量标注版（8b/a95b/2.4t）、preview、latest 与内部测试模型；</li>
 *   <li>版本排序：每厂家解析版本号取最高版本代，最多保留 {@value #KEEP_PER_PROVIDER} 个
 *       （不足时从次高版本补位）。厂商发布新模型后自动进入下拉，无需改代码。</li>
 * </ol>
 *
 * <p>结果内存缓存 10 分钟；拉取失败回退到内置兜底列表，保证下拉始终可用。</p>
 *
 * @author ai-tdc
 * @date 2026-09-10
 */
@Service
public class ModelCatalogService {

    private static final Logger log = LoggerFactory.getLogger(ModelCatalogService.class);

    /** 缓存有效期：10 分钟 */
    private static final long CACHE_TTL_MS = 10 * 60 * 1000L;

    /** 厂商接口调用超时：模型列表是轻量接口，短超时即可 */
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(10);

    /** 每家厂商最多保留的模型个数 */
    private static final int KEEP_PER_PROVIDER = 2;

    /** 厂家识别规则（LinkedHashMap 保序，DeepSeek 在前为默认厂商）：provider -> 含版本捕获组的前缀正则 */
    private static final Map<String, Pattern> PROVIDER_PREFIX_PATTERNS;

    /** 厂家展示名前缀：provider -> label 前缀 */
    private static final Map<String, String> PROVIDER_LABEL_PREFIX;

    /** label 拼装时从模型名剥离的厂家品牌前缀（小写比较）：provider -> 品牌串 */
    private static final Map<String, String> PROVIDER_STRIP_PREFIX;

    static {
        Map<String, Pattern> patterns = new LinkedHashMap<>();
        patterns.put("DeepSeek", Pattern.compile("^deepseek-v(\\d+(\\.\\d+)?)"));
        patterns.put("通义千问", Pattern.compile("^qwen(\\d+(\\.\\d+)?)"));
        patterns.put("智谱GLM", Pattern.compile("^glm-(\\d+(\\.\\d+)?)"));
        patterns.put("Kimi", Pattern.compile("^kimi-k(\\d+(\\.\\d+)?)"));
        patterns.put("MiniMax", Pattern.compile("^MiniMax/MiniMax-M(\\d+(\\.\\d+)?)"));
        PROVIDER_PREFIX_PATTERNS = java.util.Collections.unmodifiableMap(patterns);

        Map<String, String> labels = new LinkedHashMap<>();
        labels.put("DeepSeek", "DeepSeek");
        labels.put("通义千问", "Qwen");
        labels.put("智谱GLM", "GLM");
        labels.put("Kimi", "Kimi");
        labels.put("MiniMax", "MiniMax");
        PROVIDER_LABEL_PREFIX = java.util.Collections.unmodifiableMap(labels);

        Map<String, String> strips = new LinkedHashMap<>();
        strips.put("DeepSeek", "deepseek");
        strips.put("通义千问", "qwen");
        strips.put("智谱GLM", "glm");
        strips.put("Kimi", "kimi");
        strips.put("MiniMax", "minimax/minimax");
        PROVIDER_STRIP_PREFIX = java.util.Collections.unmodifiableMap(strips);
    }

    /**
     * 黑名单：专用类模型（向量/视觉/语音/翻译/代码/长文本/联网研究等）、日期快照、
     * 参数量标注开源版（qwen3-8b / -a95b / -2.4t）、preview、latest 别名、内部测试模型。
     * 注意 MiniMax 的渠道前缀 MiniMax/ 不可被 '/' 整体排除。
     */
    private static final Pattern BLACKLIST = Pattern.compile(
            "embedding|rerank|vl|omni|audio|asr|tts|ocr|vision|image|video|speech|realtime"
            + "|deep-research|deep-search|character|guard|mt-|-mt|math|coder|-code|-long|longcontext"
            + "|preview|-latest|-\\d{4}-\\d{2}-\\d{2}$|-\\d{8}$|-\\d{4}$"
            + "|-\\d+(\\.\\d+)?b(-|$)|-a\\d+b|-\\d+(\\.\\d+)?t-|sre-|test-");

    /** 同版本代内的档位排序（越小越靠前）：旗舰 max > pro > plus > turbo > flash > 其他 */
    private static final List<String> TIER_ORDER = List.of("-max", "-pro", "-plus", "-turbo", "-flash");

    /** 内置兜底列表：百炼拉取失败时使用（2026-09 实测可用的 10 个模型） */
    private static final List<ChatModelVo> DEFAULT_MODELS = List.of(
            ChatModelVo.of("deepseek-v4.1-flash", "DeepSeek-v4.1-flash", "DeepSeek"),
            ChatModelVo.of("deepseek-v4-pro", "DeepSeek-v4-pro", "DeepSeek"),
            ChatModelVo.of("qwen3.8-max", "Qwen-3.8-max", "通义千问"),
            ChatModelVo.of("qwen3.8-flash", "Qwen-3.8-flash", "通义千问"),
            ChatModelVo.of("glm-5.3", "GLM-5.3", "智谱GLM"),
            ChatModelVo.of("glm-5.2", "GLM-5.2", "智谱GLM"),
            ChatModelVo.of("kimi-k3", "Kimi-k3", "Kimi"),
            ChatModelVo.of("kimi-k2.6", "Kimi-k2.6", "Kimi"),
            ChatModelVo.of("MiniMax/MiniMax-M3", "MiniMax-M3", "MiniMax"),
            ChatModelVo.of("MiniMax/MiniMax-M2.7", "MiniMax-M2.7", "MiniMax"));

    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    @Value("${spring.ai.openai.base-url}")
    private String bailianBaseUrl;

    @Value("${spring.ai.openai.api-key}")
    private String bailianApiKey;

    private volatile List<ChatModelVo> cachedModels;
    private volatile long cachedAt;

    public ModelCatalogService() {
        // 与项目内其他类保持一致：直接自建 ObjectMapper（Spring Boot 4 默认 Jackson 3，无 Jackson 2 bean）
        this.objectMapper = new ObjectMapper();

        // 独立 HTTP 工厂：仅用于百炼 /models 轻量查询，短超时快速失败
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                java.net.http.HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
        factory.setReadTimeout(READ_TIMEOUT);
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    /**
     * 查询可选模型列表（DeepSeek 在前为默认厂商，按厂家分组输出）。
     *
     * <p>优先返回缓存；缓存过期后重新拉取百炼 /models 并筛选。
     * 拉取失败时回退内置兜底列表（不写缓存，下次请求重试）。</p>
     */
    public List<ChatModelVo> listModels() {
        List<ChatModelVo> cached = cachedModels;
        if (cached != null && System.currentTimeMillis() - cachedAt < CACHE_TTL_MS) {
            return cached;
        }

        List<String> allIds = fetchBailianModelIds();
        if (allIds.isEmpty()) {
            log.warn("Bailian model catalog fetch failed, falling back to built-in default models");
            return List.copyOf(DEFAULT_MODELS);
        }

        List<ChatModelVo> merged = filterAndPick(allIds);
        if (merged.isEmpty()) {
            log.warn("Bailian model catalog filtered to empty, falling back to built-in default models");
            return List.copyOf(DEFAULT_MODELS);
        }

        cachedModels = List.copyOf(merged);
        cachedAt = System.currentTimeMillis();
        return cachedModels;
    }

    /**
     * 三层筛选主流程：厂家分组 → 黑名单剔除 → 版本排序每厂家取最新。
     *
     * @param allIds 百炼 /models 返回的全部模型 ID
     * @return 分厂家排序后的最终模型列表
     */
    private List<ChatModelVo> filterAndPick(List<String> allIds) {
        // 按厂家分组并解析版本号（LinkedHashMap 保持 DeepSeek 在前的输出顺序）
        Map<String, List<String>> candidates = new LinkedHashMap<>();
        Map<String, Double> versions = new LinkedHashMap<>();
        for (String id : allIds) {
            if (BLACKLIST.matcher(id).find()) {
                continue;
            }
            for (Map.Entry<String, Pattern> rule : PROVIDER_PREFIX_PATTERNS.entrySet()) {
                Matcher m = rule.getValue().matcher(id);
                if (m.find()) {
                    candidates.computeIfAbsent(rule.getKey(), k -> new ArrayList<>()).add(id);
                    versions.put(id, Double.parseDouble(m.group(1)));
                    break;
                }
            }
        }

        List<ChatModelVo> result = new ArrayList<>();
        for (String provider : candidates.keySet()) {
            List<String> picked = pickLatest(candidates.get(provider), versions);
            for (String id : picked) {
                result.add(ChatModelVo.of(id, buildLabel(provider, id), provider));
            }
        }
        return result;
    }

    /**
     * 每厂家取最新版本代的模型，最多 {@value #KEEP_PER_PROVIDER} 个；不足时从次高版本补位。
     * 同版本代内按档位排序（max/pro/plus/turbo/flash），保证旗舰与快速版都保留。
     */
    private List<String> pickLatest(List<String> ids, Map<String, Double> versions) {
        List<String> sorted = new ArrayList<>(ids);
        sorted.sort(Comparator
                .comparing((String id) -> versions.get(id), Comparator.reverseOrder())
                .thenComparingInt(this::tierRank));

        double topVersion = versions.get(sorted.get(0));
        List<String> picked = new ArrayList<>();
        for (String id : sorted) {
            if (picked.size() >= KEEP_PER_PROVIDER) {
                break;
            }
            if (versions.get(id) == topVersion) {
                picked.add(id);
            }
        }
        // 最高版本代不足额时，从次高版本补位
        for (String id : sorted) {
            if (picked.size() >= KEEP_PER_PROVIDER) {
                break;
            }
            if (versions.get(id) < topVersion) {
                picked.add(id);
            }
        }
        return picked;
    }

    /** 档位序：-max=0/-pro=1/-plus=2/-turbo=3/-flash=4，其余=5 */
    private int tierRank(String id) {
        String lower = id.toLowerCase();
        for (int i = 0; i < TIER_ORDER.size(); i++) {
            if (lower.contains(TIER_ORDER.get(i))) {
                return i;
            }
        }
        return TIER_ORDER.size();
    }

    /**
     * 展示名拼装：剥离厂家品牌前缀，统一为「展示前缀-模型后缀」。
     * 例：deepseek-v4.1-flash → DeepSeek-v4.1-flash；qwen3.8-max → Qwen-3.8-max；
     * MiniMax/MiniMax-M3 → MiniMax-M3。
     */
    private String buildLabel(String provider, String modelId) {
        String strip = PROVIDER_STRIP_PREFIX.get(provider);
        String lower = modelId.toLowerCase();
        int idx = lower.indexOf(strip);
        String remainder = idx >= 0 ? modelId.substring(idx + strip.length()) : modelId;
        // qwen3.8-max 剥离后为 "3.8-max"（无横杠），统一补齐
        if (!remainder.startsWith("-")) {
            remainder = "-" + remainder;
        }
        return PROVIDER_LABEL_PREFIX.get(provider) + remainder;
    }

    /**
     * 拉取百炼模型 ID 列表（OpenAI 兼容 GET {base-url}/models）。
     * 失败只记 warn 返回空列表，由调用方走兜底。
     */
    private List<String> fetchBailianModelIds() {
        try {
            String body = restClient.get()
                    .uri(stripTrailingSlash(bailianBaseUrl) + "/models")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + bailianApiKey)
                    .retrieve()
                    .body(String.class);

            JsonNode data = objectMapper.readTree(body).path("data");
            List<String> ids = new ArrayList<>();
            if (data.isArray()) {
                for (JsonNode item : data) {
                    String id = item.path("id").asText("");
                    if (!id.isBlank()) {
                        ids.add(id);
                    }
                }
            }
            return ids;
        } catch (Exception e) {
            log.warn("Failed to fetch model catalog from Bailian: {}", e.getMessage());
            return List.of();
        }
    }

    /** 去掉 base-url 末尾斜杠，避免拼出 //models */
    private static String stripTrailingSlash(String baseUrl) {
        return baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }
}
