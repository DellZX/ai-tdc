package com.aitdc.service.chat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
 * <p>动态拉取百炼 {@code GET {base-url}/models}（约 180 个模型），经筛选后输出
 * 七家厂商各自最新发布的对话模型（共约 22 个）：</p>
 * <ol>
 *   <li>厂家白名单：DeepSeek / 通义千问 / GLM / Kimi / MiniMax / Step(阶跃) / MiMo(小米)
 *       七组前缀正则，GLM/Kimi/MiniMax 同时接受官方渠道前缀（ZHIPU/、kimi/、MiniMax/）；</li>
 *   <li>黑名单剔除：向量/视觉/语音/翻译/代码基础设施等专用模型、qwen 日期快照、
 *       参数量标注版、latest 别名、内部测试模型；DeepSeek/Kimi/Step 三家按
 *       allowPattern 豁免黑名单，用于放开日期快照（-1017）、code/preview 变体；</li>
 *   <li>排序保留：每厂家按「版本代降序 → 裸名优先于日期快照 → 上线时间降序」排序，
 *       保留该厂商配置的最新 N 个（{@link ProviderModelRule} 中 keep 字段）。
 *       厂商发布新模型后自动进入下拉，无需改代码；同规格裸名与渠道版重复时保留裸名。</li>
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

    /**
     * 厂家识别规则（LinkedHashMap 保序，DeepSeek 在前为默认厂商）。
     * prefixPattern 必须含一个版本号捕获组；keep 为该厂商下拉保留个数。
     */
    private static final Map<String, ProviderModelRule> PROVIDER_RULES;

    /**
     * 黑名单：专用类模型（向量/视觉/语音/翻译/长文本/联网研究等）、qwen 日期快照、
     * 参数量标注开源版（qwen3-8b / -a95b / -2.4t）、preview、latest 别名、内部测试模型。
     * DeepSeek/Kimi/Step 通过各自 allowPattern 豁免本名单以放开快照与 code/preview 变体。
     */
    private static final Pattern BLACKLIST = Pattern.compile(
            "embedding|rerank|vl|omni|audio|asr|tts|ocr|vision|image|video|speech|realtime"
            + "|deep-research|deep-search|character|guard|mt-|-mt|math|coder|-code|-long|longcontext"
            + "|preview|-latest|-\\d{4}-\\d{2}-\\d{2}$|-\\d{8}$|-\\d{4}$"
            + "|-\\d+(\\.\\d+)?b(-|$)|-a\\d+b|-\\d+(\\.\\d+)?t-|sre-|test-");

    /** 日期快照后缀（用于排序时让裸名排在快照前）：-1017 / -20260226 / -2026-02-26 */
    private static final Pattern DATE_SUFFIX = Pattern.compile(
            "-\\d{4}$|-\\d{8}$|-\\d{4}-\\d{2}-\\d{2}$");

    /** 同版本代内的档位排序（越小越靠前）：旗舰 max > pro > plus > turbo > flash > 其他 */
    private static final List<String> TIER_ORDER = List.of("-max", "-pro", "-plus", "-turbo", "-flash");

    /**
     * 已证实支持图片理解（vision）的模型 ID 集合（小写精确匹配）。
     * 2026-11-02 以百炼 API 实测（32x32 图）证实：deepseek 系/kimi-k3/qwen 系均支持图片输入，
     * glm-5.3 为纯文本；ZHIPU/GLM-5.3-Flash 为 GLM-5 系首个原生多模态。
     */
    private static final Set<String> VISION_MODEL_IDS = Set.of(
            "zhipu/glm-5.3-flash",
            "deepseek-v4.1-flash",
            "deepseek-v4-pro-0813",
            "kimi-k3",
            "qwen3.8-flash",
            "qwen3.7-plus",
            "qwen3.8-max");

    /** 判断模型是否支持图片理解：小写化后精确匹配已证实集合 */
    private boolean isVisionModel(String modelId) {
        return VISION_MODEL_IDS.contains(modelId.toLowerCase());
    }

    /** 内置兜底列表：百炼拉取失败时使用（2026-10 实测可用的各厂商最新模型） */
    private static final List<ChatModelVo> DEFAULT_MODELS = List.of(
            // deepseek-v4.1-flash 当前主模型，实测支持图片理解（vision=true）
            ChatModelVo.of("deepseek-v4.1-flash", "DeepSeek-v4.1-flash", "DeepSeek", true),
            ChatModelVo.of("deepseek-v4.1-flash-1017", "DeepSeek-v4.1-flash-1017", "DeepSeek"),
            ChatModelVo.of("deepseek-v4-pro", "DeepSeek-v4-pro", "DeepSeek"),
            ChatModelVo.of("deepseek-v4-pro-0813", "DeepSeek-v4-pro-0813", "DeepSeek", true),
            ChatModelVo.of("qwen3.8-max", "Qwen-3.8-max", "通义千问", true),
            ChatModelVo.of("qwen3.8-flash", "Qwen-3.8-flash", "通义千问", true),
            ChatModelVo.of("qwen3.7-max", "Qwen-3.7-max", "通义千问"),
            ChatModelVo.of("glm-5.3-prime", "GLM-5.3-prime", "智谱GLM"),
            ChatModelVo.of("ZHIPU/GLM-5.3-FlashX", "GLM-5.3-FlashX", "智谱GLM"),
            ChatModelVo.of("glm-5.3", "GLM-5.3", "智谱GLM"),
            // 5.3-Flash 为 GLM-5 系首个原生多模态（vision=true），其余 GLM 型号均为纯文本
            ChatModelVo.of("ZHIPU/GLM-5.3-Flash", "GLM-5.3-Flash", "智谱GLM", true),
            ChatModelVo.of("kimi-k3", "Kimi-k3", "Kimi"),
            ChatModelVo.of("kimi/kimi-k2.8-preview", "Kimi-k2.8-preview", "Kimi"),
            ChatModelVo.of("kimi-k2.7-code", "Kimi-k2.7-code", "Kimi"),
            ChatModelVo.of("kimi/kimi-k2.7-code-highspeed", "Kimi-k2.7-code-highspeed", "Kimi"),
            ChatModelVo.of("MiniMax/MiniMax-M3", "MiniMax-M3", "MiniMax"),
            ChatModelVo.of("MiniMax/MiniMax-M2.7", "MiniMax-M2.7", "MiniMax"),
            ChatModelVo.of("MiniMax-M2.5", "MiniMax-M2.5", "MiniMax"),
            ChatModelVo.of("stepfun/step-5-preview", "Step-5-preview", "阶跃Step"),
            ChatModelVo.of("stepfun/step-3.7-flash", "Step-3.7-flash", "阶跃Step"),
            ChatModelVo.of("xiaomi/mimo-v2.6-pro-ultraspeed", "MiMo-v2.6-pro-ultraspeed", "小米MiMo"),
            ChatModelVo.of("xiaomi/mimo-v2.5-pro", "MiMo-v2.5-pro", "小米MiMo"));

    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    @Value("${spring.ai.openai.base-url}")
    private String bailianBaseUrl;

    @Value("${spring.ai.openai.api-key}")
    private String bailianApiKey;

    private volatile List<ChatModelVo> cachedModels;
    private volatile long cachedAt;

    static {
        Map<String, ProviderModelRule> rules = new LinkedHashMap<>();
        // DeepSeek：豁免黑名单以放开日期快照（-1017 / -0813 / -0731），裸名与快照一并展示
        rules.put("DeepSeek", new ProviderModelRule("DeepSeek",
                Pattern.compile("^deepseek-v(\\d+(\\.\\d+)?)"),
                Pattern.compile("^deepseek"), "DeepSeek", 4,
                Pattern.compile("^deepseek-v\\d")));
        // 通义千问：仅放数字版本系，qwen-max/plus/flash 经典款与日期快照维持黑名单/正则排除
        rules.put("通义千问", new ProviderModelRule("通义千问",
                Pattern.compile("^qwen(\\d+(\\.\\d+)?)"),
                Pattern.compile("^qwen"), "Qwen", 3, null));
        // 智谱GLM：接受 ZHIPU/ 渠道前缀（5.3-Flash / 5.3-FlashX 仅渠道版在售）
        rules.put("智谱GLM", new ProviderModelRule("智谱GLM",
                Pattern.compile("^(?i:(?:ZHIPU/)?glm)-(\\d+(\\.\\d+)?)"),
                Pattern.compile("^(?i:(?:zhipu/)?glm)"), "GLM", 4, null));
        // Kimi：豁免黑名单以放开 code / preview 系变体，接受 kimi/ 渠道前缀
        rules.put("Kimi", new ProviderModelRule("Kimi",
                Pattern.compile("^(?:kimi/)?kimi-k(\\d+(\\.\\d+)?)"),
                Pattern.compile("^(?:kimi/)?kimi"), "Kimi", 4,
                Pattern.compile("^kimi")));
        // MiniMax：接受 MiniMax/ 渠道前缀，speech 语音系列由黑名单排除
        rules.put("MiniMax", new ProviderModelRule("MiniMax",
                Pattern.compile("^(?:MiniMax/)?MiniMax-M(\\d+(\\.\\d+)?)"),
                Pattern.compile("^(?:MiniMax/)?MiniMax"), "MiniMax", 3, null));
        // 阶跃Step：豁免黑名单以放开 step-5-preview
        rules.put("阶跃Step", new ProviderModelRule("阶跃Step",
                Pattern.compile("^stepfun/step-(\\d+(\\.\\d+)?)"),
                Pattern.compile("^stepfun/step"), "Step", 2,
                Pattern.compile("^stepfun/step")));
        // 小米MiMo
        rules.put("小米MiMo", new ProviderModelRule("小米MiMo",
                Pattern.compile("^xiaomi/mimo-v(\\d+(\\.\\d+)?)"),
                Pattern.compile("^xiaomi/mimo"), "MiMo", 2, null));
        PROVIDER_RULES = java.util.Collections.unmodifiableMap(rules);
    }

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

        Map<String, Long> allModels = fetchBailianModels();
        if (allModels.isEmpty()) {
            log.warn("Bailian model catalog fetch failed, falling back to built-in default models");
            return List.copyOf(DEFAULT_MODELS);
        }

        List<ChatModelVo> merged = filterAndPick(allModels);
        if (merged.isEmpty()) {
            log.warn("Bailian model catalog filtered to empty, falling back to built-in default models");
            return List.copyOf(DEFAULT_MODELS);
        }

        cachedModels = List.copyOf(merged);
        cachedAt = System.currentTimeMillis();
        return cachedModels;
    }

    /**
     * 三层筛选主流程：厂家分组 → 黑名单/豁免判定 + 同规格去重 → 版本与上线时间排序每厂家取最新。
     *
     * @param allModels 百炼 /models 返回的 模型ID -> 上线时间戳（epoch 秒）
     * @return 分厂家排序后的最终模型列表
     */
    private List<ChatModelVo> filterAndPick(Map<String, Long> allModels) {
        // 按厂家分组（LinkedHashMap 保持 DeepSeek 在前的输出顺序）；同厂家按剥前缀后的规格名去重
        Map<String, Map<String, String>> candidates = new LinkedHashMap<>();
        Map<String, Double> versions = new LinkedHashMap<>();
        for (Map.Entry<String, Long> entry : allModels.entrySet()) {
            String id = entry.getKey();
            ProviderModelRule rule = matchRule(id);
            if (rule == null) {
                continue;
            }
            String remainder = rule.getStripPattern().matcher(id).replaceFirst("");
            Map<String, String> providerIds = candidates.computeIfAbsent(
                    rule.getProvider(), k -> new LinkedHashMap<>());
            String existed = providerIds.get(remainder);
            // 同规格裸名与渠道版重复（如 glm-5.3 与 ZHIPU/GLM-5.3）时保留裸名（不含 '/' 的一方）
            if (existed == null || (existed.contains("/") && !id.contains("/"))) {
                providerIds.put(remainder, id);
                versions.put(id, parseVersion(rule, id));
            }
        }

        List<ChatModelVo> result = new ArrayList<>();
        for (Map.Entry<String, Map<String, String>> entry : candidates.entrySet()) {
            ProviderModelRule rule = PROVIDER_RULES.get(entry.getKey());
            List<String> picked = pickLatest(entry.getValue().values(), versions, allModels, rule.getKeep());
            for (String id : picked) {
                // 动态列表同样按已证实集合打 vision 标，前端据此展示「图片」标签
                result.add(ChatModelVo.of(id, buildLabel(rule, id), rule.getProvider(), isVisionModel(id)));
            }
        }
        return result;
    }

    /** 按 PROVIDER_RULES 顺序匹配厂家规则：先判黑名单豁免，再判黑名单，最后匹配前缀正则 */
    private ProviderModelRule matchRule(String id) {
        for (ProviderModelRule rule : PROVIDER_RULES.values()) {
            if (rule.getPrefixPattern().matcher(id).find()) {
                Pattern allow = rule.getAllowPattern();
                boolean allowed = allow != null && allow.matcher(id).find();
                if (!allowed && BLACKLIST.matcher(id).find()) {
                    return null;
                }
                return rule;
            }
        }
        return null;
    }

    /** 从规则正则的捕获组解析版本号（如 4.1 -> 4.1），解析失败按 0 处理排最后 */
    private double parseVersion(ProviderModelRule rule, String id) {
        Matcher m = rule.getPrefixPattern().matcher(id);
        try {
            return m.find() ? Double.parseDouble(m.group(1)) : 0d;
        } catch (NumberFormatException e) {
            return 0d;
        }
    }

    /**
     * 每厂家取最新发布的模型，最多 keep 个。排序规则：版本代降序 → 裸名优先于日期快照
     * （裸名默认指向最新 checkpoint，做默认选中更稳）→ 档位排序（max 旗舰在 flash 前）
     * → 上线时间降序（新发布的能力更强）。
     */
    private List<String> pickLatest(Iterable<String> ids, Map<String, Double> versions,
                                    Map<String, Long> createdByIds, int keep) {
        List<String> sorted = new ArrayList<>();
        ids.forEach(sorted::add);
        sorted.sort(Comparator
                .comparing((String id) -> versions.get(id), Comparator.reverseOrder())
                .thenComparingInt(id -> DATE_SUFFIX.matcher(id).find() ? 1 : 0)
                .thenComparingInt(this::tierRank)
                .thenComparing(id -> createdByIds.getOrDefault(id, 0L), Comparator.reverseOrder()));

        List<String> picked = new ArrayList<>();
        for (String id : sorted) {
            if (picked.size() >= keep) {
                break;
            }
            picked.add(id);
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
     * 展示名拼装：剥厂家品牌前缀，统一为「展示前缀-模型后缀」。
     * 例：deepseek-v4.1-flash-1017 → DeepSeek-v4.1-flash-1017；
     * ZHIPU/GLM-5.3-FlashX → GLM-5.3-FlashX；stepfun/step-5-preview → Step-5-preview。
     */
    private String buildLabel(ProviderModelRule rule, String modelId) {
        String remainder = rule.getStripPattern().matcher(modelId).replaceFirst("");
        // qwen3.8-max 剥离后为 "3.8-max"（无横杠），统一补齐
        if (!remainder.startsWith("-")) {
            remainder = "-" + remainder;
        }
        return rule.getLabelPrefix() + remainder;
    }

    /**
     * 解析动态备用模型（主模型降级用）。
     *
     * <p>模型迭代快，写死的备用模型名会随厂商下线而失效。备用模型与主模型同走百炼渠道，
     * 因此直接从当前可用列表（实时筛选，10 分钟缓存，失败走内置兜底列表）中选一个
     * flash 轻量模型：排除主模型自身后，按优先级取第一个——异厂商优先（主模型所在
     * 厂商整体故障时仍有备份）→ qwen 系优先（长期实测工具调用稳定）→ 列表顺序。</p>
     *
     * @param primaryModel 当前主模型名（排除自身与判定厂商用），可为 null
     * @return 备用模型 id；列表中无可用 flash 候选时返回 null（调用方走写死兜底）
     */
    public String resolveFallbackModel(String primaryModel) {
        List<ChatModelVo> models = listModels();

        // 主模型厂商：从列表反查（列表筛选口径与厂商标注同源，查不到视为厂商未知=异厂商处理）
        String primaryProvider = null;
        if (primaryModel != null && !primaryModel.isBlank()) {
            for (ChatModelVo model : models) {
                if (primaryModel.equals(model.getModelId())) {
                    primaryProvider = model.getProvider();
                    break;
                }
            }
        }

        String candidate = null;
        int candidateScore = Integer.MAX_VALUE;
        for (ChatModelVo model : models) {
            String id = model.getModelId();
            if (id == null || id.isBlank() || id.equals(primaryModel)
                    || !id.toLowerCase().contains("flash")) {
                continue;
            }
            // 评分：异厂商 0 / 同厂商 10，qwen 系再减 1（同分取列表靠前者）
            int score = (primaryProvider != null && primaryProvider.equals(model.getProvider()) ? 10 : 0)
                    + (id.toLowerCase().startsWith("qwen") ? 0 : 1);
            if (score < candidateScore) {
                candidateScore = score;
                candidate = id;
            }
        }
        if (candidate != null) {
            log.info("Fallback model resolved: primary={}, fallback={}", primaryModel, candidate);
        }
        return candidate;
    }

    /**
     * 拉取百炼模型列表（OpenAI 兼容 GET {base-url}/models）。
     *
     * @return 模型ID -> 上线时间戳（epoch 秒），保持接口返回顺序；失败只记 warn 返回空 Map，由调用方走兜底
     */
    private Map<String, Long> fetchBailianModels() {
        try {
            String body = restClient.get()
                    .uri(stripTrailingSlash(bailianBaseUrl) + "/models")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + bailianApiKey)
                    .retrieve()
                    .body(String.class);

            JsonNode data = objectMapper.readTree(body).path("data");
            Map<String, Long> models = new LinkedHashMap<>();
            if (data.isArray()) {
                for (JsonNode item : data) {
                    String id = item.path("id").asText("");
                    if (!id.isBlank()) {
                        models.put(id, item.path("created").asLong(0L));
                    }
                }
            }
            return models;
        } catch (Exception e) {
            log.warn("Failed to fetch model catalog from Bailian: {}", e.getMessage());
            return Map.of();
        }
    }

    /** 去掉 base-url 末尾斜杠，避免拼出 //models */
    private static String stripTrailingSlash(String baseUrl) {
        return baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }
}
