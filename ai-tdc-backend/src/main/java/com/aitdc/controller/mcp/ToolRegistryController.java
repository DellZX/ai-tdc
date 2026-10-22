package com.aitdc.controller.mcp;

import java.util.List;
import java.util.Map;

import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.dto.PageApiRelSaveRequest;
import com.aitdc.dto.ToolRegistryEntry;
import com.aitdc.model.PageApiRel;
import com.aitdc.service.chat.PageApiRelService;
import com.aitdc.service.mcp.DynamicToolService;
import com.aitdc.service.mcp.ToolRegistryAiService;
import com.aitdc.service.mcp.ToolRegistryService;
import com.aitdc.service.mcp.ToolRegistryStore;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 工具注册中心管理接口（工具管理页后端）。
 *
 * <p>路径前缀 /ai-tdc/tool-registry（/ai-tdc/ 前缀登录即放行）。注册中心只维护
 * 动态接口工具的检索元数据（静态工具不进表）：人工精修 description/keywords/param_desc
 * 后（source=manual），语义检索与动态工具 schema 注入即时生效。
 * 动态同步由启动 + 每小时定时任务自动完成，管理页也可手动触发。</p>
 *
 * <ul>
 *   <li>GET /list：分页 + 筛选（keyword/status），行含向量状态 has_embedding</li>
 *   <li>GET /detail：单条全字段 + 向量预览文本</li>
 *   <li>POST /update：保存人工字段（source=manual）+ 即时重建该条向量</li>
 *   <li>POST /sync-dynamic：手动触发动态工具同步（含增量向量化）</li>
 *   <li>POST /ai-generate：AI 补全生成描述/关键词/参数说明（id 单条，或 limit 批量）</li>
 *   <li>POST /rebuild-embeddings：全量重建语义向量（同步执行）</li>
 *   <li>GET /search-test：语义检索试跑（管理页调试检索效果）</li>
 *   <li>POST /cache-refresh：手动清动态工具权限快照（改权限后立即生效）</li>
 * </ul>
 *
 * @author ai-tdc
 * @date 2026-10-10
 */
@RestController
@RequestMapping("/ai-tdc/tool-registry")
@Validated
public class ToolRegistryController {

    private final ToolRegistryService registryService;
    private final ToolRegistryStore registryStore;
    private final DynamicToolService dynamicToolService;
    private final ToolRegistryAiService aiService;
    private final PageApiRelService pageApiRelService;

    public ToolRegistryController(ToolRegistryService registryService,
            ToolRegistryStore registryStore,
            DynamicToolService dynamicToolService,
            ToolRegistryAiService toolRegistryAiService,
            PageApiRelService pageApiRelService) {
        this.registryService = registryService;
        this.registryStore = registryStore;
        this.dynamicToolService = dynamicToolService;
        this.aiService = toolRegistryAiService;
        this.pageApiRelService = pageApiRelService;
    }

    /** 管理列表：分页 + 筛选，每行含向量状态 has_embedding */
    @GetMapping("/list")
    public Map<String, Object> list(
            @Positive @RequestParam(name = "page_num", defaultValue = "1") int pageNum,
            @Min(1) @Max(500) @RequestParam(name = "page_size", defaultValue = "20") int pageSize,
            @Size(max = 100) @RequestParam(name = "keyword", required = false) String keyword,
            @Size(max = 16) @RequestParam(name = "status", required = false) String status) {
        List<ToolRegistryEntry> list = registryStore.listPage(
            keyword, status, (pageNum - 1) * pageSize, pageSize);
        int total = registryStore.countPage(keyword, status);
        return Map.of("total", total, "list", list);
    }

    /** 单条详情：全字段 + 向量预览文本（前端编辑回显与预览校验共用） */
    @GetMapping("/detail")
    public Map<String, Object> detail(@Positive @RequestParam(name = "id") Integer id) {
        ToolRegistryEntry entry = registryStore.findById(id);
        if (entry == null) {
            throw new IllegalStateException("注册条目不存在: id=" + id);
        }
        // 预览文本与向量重建共用同一拼接方法，保证所见即所嵌入
        return Map.of(
            "entry", entry,
            "preview_text", registryStore.buildEmbeddingText(entry));
    }

    /** 保存人工字段（source 置 manual）+ 即时重建该条向量 */
    @PostMapping("/update")
    public Map<String, Object> update(
            @Positive @RequestParam(name = "id") Integer id,
            @Size(max = 2000) @RequestParam(name = "description", required = false) String description,
            @Size(max = 500) @RequestParam(name = "keywords", required = false) String keywords,
            @Size(max = 8000) @RequestParam(name = "param_desc", required = false) String paramDescJson,
            @Size(max = 16) @RequestParam(name = "status", required = false) String status) {
        return registryService.updateEntry(id, description, keywords, paramDescJson, status);
    }

    /** 手动触发动态工具同步（backend_api 改库后即时生效，含新增条目增量向量化） */
    @PostMapping("/sync-dynamic")
    public Map<String, Object> syncDynamic() {
        int synced = registryService.syncDynamicTools();
        int embedded = registryService.embedMissing();
        return Map.of("synced", synced, "embedded", embedded);
    }

    /**
     * AI 补全生成描述/关键词/参数说明（LLM，素材=反射元数据+路径）。
     * id 传单条生成；否则按 limit 批量补全缺失条目（keywords 或 param_desc 为空的启用动态工具）。
     */
    @PostMapping("/ai-generate")
    public Map<String, Object> aiGenerate(
            @Positive @RequestParam(name = "id", required = false) Integer id,
            @Min(1) @Max(100) @RequestParam(name = "limit", defaultValue = "20") int limit) {
        if (id != null) {
            boolean ok = aiService.generateById(id);
            return Map.of("scanned", 1, "generated", ok ? 1 : 0, "failed", ok ? 0 : 1);
        }
        return aiService.generateMissing(limit);
    }

    /** 全量重建语义向量（同步执行，条数大时前端需等待） */
    @PostMapping("/rebuild-embeddings")
    public Map<String, Object> rebuildEmbeddings() {
        return Map.of("rebuilt", registryService.rebuildEmbeddings());
    }

    /** 语义检索试跑：返回带 distance 的命中条目（管理页调试检索效果） */
    @GetMapping("/search-test")
    public List<ToolRegistryEntry> searchTest(
            @Size(max = 200) @RequestParam(name = "query") String query,
            @Min(1) @Max(50) @RequestParam(name = "limit", defaultValue = "10") int limit) {
        return registryService.searchTest(query, limit);
    }

    /** 手动清动态工具权限快照（权限改库后立即生效，不必等 5 分钟 TTL） */
    @PostMapping("/cache-refresh")
    public Map<String, Object> cacheRefresh() {
        dynamicToolService.invalidateAllCache();
        return Map.of("cleared", true);
    }

    // ==================== 页面接口映射（工具管理页「页面接口映射」Tab） ====================

    /** 页面接口映射列表：全部活跃映射（前端按 page_route 分组展示） */
    @GetMapping("/page-api-rel/list")
    public List<Map<String, Object>> pageApiRelList() {
        return pageApiRelService.listAll().stream()
            .map(rel -> Map.<String, Object>of(
                "id", rel.getId(),
                "page_route", rel.getPageRoute(),
                "api_path", rel.getApiPath(),
                "http_method", rel.getHttpMethod()))
            .toList();
    }

    /** 全量覆盖某页面的映射（软删旧行后插入新行，事务内完成） */
    @PostMapping("/page-api-rel/save")
    public Map<String, Object> pageApiRelSave(@Valid @RequestBody PageApiRelSaveRequest param) {
        List<PageApiRel> records = param.apis().stream()
            .map(item -> {
                PageApiRel rel = new PageApiRel();
                rel.setApiPath(item.apiPath());
                rel.setHttpMethod(item.httpMethod());
                return rel;
            })
            .toList();
        pageApiRelService.replaceRoute(param.pageRoute(), records);
        return Map.of("saved", records.size());
    }

    /** 删除某页面全部映射（逻辑删除） */
    @DeleteMapping("/page-api-rel/delete")
    public Map<String, Object> pageApiRelDelete(@NotBlank @Size(max = 200)
            @RequestParam(name = "page_route") String pageRoute) {
        pageApiRelService.deleteRoute(pageRoute);
        return Map.of("deleted", true);
    }
}
