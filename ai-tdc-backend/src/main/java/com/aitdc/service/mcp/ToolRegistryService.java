package com.aitdc.service.mcp;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.aitdc.dto.ToolRegistryEntry;
import com.aitdc.mcp.tool.DynamicApiToolCallback;
import com.aitdc.model.BackendApi;
import com.aitdc.model.BackendApiOperation;
import com.aitdc.model.BackendOperation;
import com.aitdc.model.HttpMethod;
import com.aitdc.service.permission.BackendApiService;
import com.aitdc.service.permission.BackendApiOperationService;
import com.aitdc.service.permission.BackendOperationService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 工具元数据注册中心服务。
 *
 * <p>注册中心只维护<b>动态接口工具</b>（backend_api → ai_td_tool_registry），
 * 静态工具不进表（将被 center-data 接口逐步替代退役，检索走词法即可）：
 * <ul>
 *   <li><b>动态同步</b>：启动 + 每小时定时把 backend_api 全量按 api_id 登记
 *       （跳过 /ai-tdc/ 前缀，source=manual 的人工修改不被覆盖，Store.upsertAuto 保证）；</li>
 *   <li><b>增量向量化</b>：同步后对尚未建向量的启用条目补建语义向量，
 *       新同步的工具无需人工触发即可被语义检索命中；</li>
 * </ul>
 * 同步失败只告警不影响主流程——检索主链路（词法）不依赖注册中心。</p>
 *
 * @author ai-tdc
 * @date 2026-10-10
 */
@Service
public class ToolRegistryService {

    private static final Logger log = LoggerFactory.getLogger(ToolRegistryService.class);

    private static final String STATUS_ENABLED = "enabled";
    private static final String STATUS_DISABLED = "disabled";

    /** 每轮定时同步 AI 补全条数上限（控制 LLM 调用量，存量缺口多轮逐步补齐） */
    private static final int AI_GENERATE_BATCH_LIMIT = 50;

    private final ToolRegistryStore registryStore;
    private final BackendApiService backendApiService;
    private final BackendApiOperationService backendApiOperationService;
    private final BackendOperationService backendOperationService;
    private final EmbeddingModel embeddingModel;
    private final ToolRegistryAiService toolRegistryAiService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public ToolRegistryService(ToolRegistryStore registryStore,
            BackendApiService backendApiService,
            BackendApiOperationService backendApiOperationService,
            BackendOperationService backendOperationService,
            EmbeddingModel embeddingModel,
            ToolRegistryAiService toolRegistryAiService) {
        this.registryStore = registryStore;
        this.backendApiService = backendApiService;
        this.backendApiOperationService = backendApiOperationService;
        this.backendOperationService = backendOperationService;
        this.embeddingModel = embeddingModel;
        this.toolRegistryAiService = toolRegistryAiService;
    }

    /** 启动登记：动态全量同步 + 增量向量化，失败仅告警不阻断启动 */
    @EventListener(ApplicationReadyEvent.class)
    public void registerOnStartup() {
        try {
            int dynamicCount = syncDynamicTools();
            int embedded = embedMissing();
            log.info("[ToolRegistry] 启动登记完成: 动态同步 {} 条, 增量向量 {} 条",
                dynamicCount, embedded);
        } catch (Exception e) {
            log.warn("[ToolRegistry] 启动登记失败（检索降级纯词法，不影响主流程）: {}", e.getMessage());
        }
    }

    /** 每小时定时同步 backend_api：新接口自动入表 + AI 补全描述（限流） + 补建向量（改库后最迟 1 小时生效） */
    @Scheduled(cron = "0 0 * * * *")
    public void hourlySync() {
        try {
            int synced = syncDynamicTools();
            // AI 补全（限流 20 条/轮，失败不阻断向量补建）：存量缺口按 20/小时逐步补齐
            Map<String, Object> aiResult = toolRegistryAiService.generateMissing(AI_GENERATE_BATCH_LIMIT);
            int aiGenerated = (Integer) aiResult.get("generated");
            int aiFailed = (Integer) aiResult.get("failed");
            int embedded = embedMissing();
            if (synced > 0 || embedded > 0 || aiGenerated > 0) {
                log.info("[ToolRegistry] 定时同步: 动态 {} 条, AI 补全 {} 条(失败 {}), 增量向量 {} 条",
                    synced, aiGenerated, aiFailed, embedded);
            }
        } catch (Exception e) {
            log.warn("[ToolRegistry] 定时同步失败（下个周期重试）: {}", e.getMessage());
        }
    }

    /** 动态工具同步：backend_api 全量按 api_id 登记（跳过 /ai-tdc/ 前缀），返回同步条数 */
    public int syncDynamicTools() {
        List<BackendApi> allApis = backendApiService.queryAll();

        // 权限链搬运：apiId -> 关联 operation 名集合（运行时权限判定只读注册中心，不再查 MySQL）
        Map<Integer, String> operationNamesByApiId = loadOperationNames(allApis);

        int count = 0;
        for (BackendApi api : allApis) {
            if (api.getId() == null || api.getPattern() == null || api.getPattern().isBlank()
                    || api.getPattern().startsWith("/ai-tdc/")) {
                continue;
            }
            HttpMethod method = HttpMethod.fromId(api.getHttpMethodId());
            if (method == null) {
                continue;
            }

            ToolRegistryEntry entry = new ToolRegistryEntry();
            entry.setApiId(api.getId());
            entry.setToolName(DynamicApiToolCallback.generateToolName(api.getPattern(), method));
            entry.setDescription(api.getDescription() == null ? "" : api.getDescription());
            entry.setKeywords("");
            entry.setParamDesc(Map.of());
            entry.setStatus(STATUS_ENABLED);
            entry.setSource("auto_dynamic");
            entry.setHttpMethod(method.name());
            entry.setPath(api.getPattern());
            entry.setOperationNames(operationNamesByApiId.getOrDefault(api.getId(), ""));
            registryStore.upsertAuto(entry);
            count++;
        }
        return count;
    }

    /** 权限链搬运：批量查 apiOp + operation，内存 join 出 apiId -> 逗号分隔 operation 名集合 */
    private Map<Integer, String> loadOperationNames(List<BackendApi> allApis) {
        List<Integer> apiIds = new ArrayList<>(allApis.size());
        for (BackendApi api : allApis) {
            if (api.getId() != null) {
                apiIds.add(api.getId());
            }
        }
        if (apiIds.isEmpty()) {
            return Map.of();
        }

        List<BackendApiOperation> allApiOps = backendApiOperationService.queryByApiIds(apiIds);

        // operationId -> operation 名（权限判定的比对基准，与 authorities 一致）
        Set<Integer> operationIds = new LinkedHashSet<>();
        for (BackendApiOperation apiOp : allApiOps) {
            if (apiOp.getOperationId() != null) {
                operationIds.add(apiOp.getOperationId());
            }
        }
        Map<Integer, String> operationNameById = new HashMap<>();
        for (BackendOperation operation : backendOperationService.queryByIds(operationIds)) {
            if (operation.getId() != null && operation.getName() != null) {
                operationNameById.put(operation.getId(), operation.getName());
            }
        }

        // 同一 api 多个 operation 逗号拼接（命中任一即有权限）
        Map<Integer, String> result = new HashMap<>();
        for (BackendApiOperation apiOp : allApiOps) {
            String name = operationNameById.get(apiOp.getOperationId());
            if (name == null || apiOp.getApiId() == null) {
                continue;
            }
            String merged = result.containsKey(apiOp.getApiId())
                ? result.get(apiOp.getApiId()) + "," + name
                : name;
            result.put(apiOp.getApiId(), merged);
        }
        return result;
    }

    /** 增量向量化：启用但无向量的条目批量 embed 回写（定时同步/手动同步后调用），返回补建条数 */
    public int embedMissing() {
        List<ToolRegistryEntry> entries = registryStore.listEnabledMissingEmbedding();
        if (entries.isEmpty()) {
            return 0;
        }

        List<String> texts = new ArrayList<>(entries.size());
        for (ToolRegistryEntry entry : entries) {
            texts.add(registryStore.buildEmbeddingText(entry));
        }
        // 批量 embed（BailianEmbeddingModel 内部按 10 条子批），一次算完再逐条回写
        List<float[]> vectors = embeddingModel.embed(texts);
        for (int i = 0; i < entries.size(); i++) {
            registryStore.updateEmbedding(entries.get(i).getId(), vectors.get(i));
        }
        return entries.size();
    }

    /** 全量重建语义向量：启用条目批量 embed 后逐条回写，返回重建条数（同步执行） */
    public int rebuildEmbeddings() {
        List<ToolRegistryEntry> entries = registryStore.listEnabled();
        if (entries.isEmpty()) {
            return 0;
        }

        List<String> texts = new ArrayList<>(entries.size());
        for (ToolRegistryEntry entry : entries) {
            texts.add(registryStore.buildEmbeddingText(entry));
        }
        List<float[]> vectors = embeddingModel.embed(texts);
        for (int i = 0; i < entries.size(); i++) {
            registryStore.updateEmbedding(entries.get(i).getId(), vectors.get(i));
        }
        log.info("[ToolRegistry] 向量重建完成: {} 条", entries.size());
        return entries.size();
    }

    /**
     * 管理页编辑：description/keywords/paramDesc/status（null 保留现值），
     * source 置 manual 防自动同步覆盖；保存即重建该条向量（对齐表元数据 D4 决策）。
     */
    public Map<String, Object> updateEntry(Integer id, String description, String keywords,
            String paramDescJson, String status) {
        ToolRegistryEntry existing = registryStore.findById(id);
        if (existing == null) {
            throw new IllegalStateException("注册条目不存在: id=" + id);
        }

        String desc = description == null ? existing.getDescription() : description;
        String kws = keywords == null ? existing.getKeywords() : keywords;
        Map<String, String> paramDesc = paramDescJson == null
            ? existing.getParamDesc() : parseParamDesc(paramDescJson);
        String normalizedStatus = status == null || status.isBlank()
            ? existing.getStatus()
            : (STATUS_DISABLED.equalsIgnoreCase(status) ? STATUS_DISABLED : STATUS_ENABLED);

        int updated = registryStore.updateEditable(id, desc, kws, paramDesc, normalizedStatus);

        // 保存即重建向量，保证检索语义与人工校对后的字段一致；失败不回滚编辑（可手动重跑全量重建）
        boolean embeddingRebuilt = rebuildSingle(existing.getId());
        return Map.of("updated", updated > 0, "embedding_rebuilt", embeddingRebuilt);
    }

    /** 检索试跑：注册中心语义检索（管理页调试用），返回带 distance 的条目 */
    public List<ToolRegistryEntry> searchTest(String query, int limit) {
        try {
            return registryStore.searchByVector(embeddingModel.embed(query), limit);
        } catch (Exception e) {
            log.warn("[ToolRegistry] 检索试跑失败: {}", e.getMessage());
            return List.of();
        }
    }

    /** 单条重建向量（编辑保存后即时刷新语义） */
    private boolean rebuildSingle(Integer id) {
        try {
            ToolRegistryEntry entry = registryStore.findById(id);
            if (entry == null) {
                return false;
            }
            registryStore.updateEmbedding(id,
                embeddingModel.embed(registryStore.buildEmbeddingText(entry)));
            return true;
        } catch (Exception e) {
            log.warn("[ToolRegistry] 单条向量重建失败 (id={}): {}", id, e.getMessage());
            return false;
        }
    }

    /** param_desc JSON 解析（管理页入参校验：非法 JSON 直接报错给前端） */
    private Map<String, String> parseParamDesc(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, String>>() { });
        } catch (Exception e) {
            throw new IllegalArgumentException("param_desc 不是合法的 JSON 对象: " + e.getMessage());
        }
    }
}
