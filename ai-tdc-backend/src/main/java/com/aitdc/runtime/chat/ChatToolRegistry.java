package com.aitdc.runtime.chat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import com.aitdc.config.ToolExecutionProperties;
import com.aitdc.mcp.tool.AccessStatisticsTools;
import com.aitdc.mcp.tool.ChartTools;
import com.aitdc.mcp.tool.CopyrightKpiTools;
import com.aitdc.mcp.tool.CrawlerTools;
import com.aitdc.mcp.tool.DashiTrackTools;
import com.aitdc.mcp.tool.DbQueryTools;
import com.aitdc.mcp.tool.DmhWhitelistTools;
import com.aitdc.mcp.tool.DocumentTools;
import com.aitdc.mcp.tool.TableExploreTools;
import com.aitdc.mcp.tool.DmhTrackDataTools;
import com.aitdc.mcp.tool.DouyinMonitorTools;
import com.aitdc.mcp.tool.MiscTools;
import com.aitdc.mcp.tool.NeteaseCrawlerTools;
import com.aitdc.mcp.tool.QishuiTools;
import com.aitdc.mcp.tool.SandboxTools;
import com.aitdc.mcp.tool.ShowstartTools;
import com.aitdc.mcp.tool.SkillTools;
import com.aitdc.mcp.tool.TdcTools;
import com.aitdc.mcp.tool.ToolCallMetaTool;
import com.aitdc.mcp.tool.ToolCatalog;
import com.aitdc.mcp.tool.ToolSearchMetaTool;
import com.aitdc.mcp.tool.TmeRadarTools;
import com.aitdc.mcp.tool.TrackMktKpiTools;
import com.aitdc.mcp.tool.TrendHotspotTools;
import com.aitdc.mcp.tool.UserProfileMemoryTools;
import com.aitdc.mcp.tool.WebSearchTools;
import com.aitdc.service.mcp.DynamicToolService;
import com.aitdc.service.mcp.ToolRegistryStore;

/**
 * 聊天运行时工具注册表。
 *
 * <p>先统一收敛静态工具与按权限生成的动态工具，后续再继续扩展成多 preset 的工具装配中心。</p>
 */
@Service
public class ChatToolRegistry {

    private static final Logger log = LoggerFactory.getLogger(ChatToolRegistry.class);

    private final TdcTools tdcTools;
    private final DmhTrackDataTools dmhTrackDataTools;
    private final SkillTools skillTools;
    private final TmeRadarTools tmeRadarTools;
    private final DouyinMonitorTools douyinMonitorTools;
    private final CopyrightKpiTools copyrightKpiTools;
    private final NeteaseCrawlerTools neteaseCrawlerTools;
    private final QishuiTools qishuiTools;
    private final AccessStatisticsTools accessStatisticsTools;
    private final DmhWhitelistTools dmhWhitelistTools;
    private final DashiTrackTools dashiTrackTools;
    private final ChartTools chartTools;
    private final TrendHotspotTools trendHotspotTools;
    private final TrackMktKpiTools trackMktKpiTools;
    private final ShowstartTools showstartTools;
    private final MiscTools miscTools;
    private final CrawlerTools crawlerTools;
    private final SandboxTools sandboxTools;
    private final WebSearchTools webSearchTools;
    private final DbQueryTools dbQueryTools;
    private final TableExploreTools tableExploreTools;
    private final DocumentTools documentTools;
    private final UserProfileMemoryTools userProfileMemoryTools;
    private final DynamicToolService dynamicToolService;
    private final ToolExecutionProperties toolProperties;
    private final ToolRegistryStore toolRegistryStore;
    private final EmbeddingModel embeddingModel;

    public ChatToolRegistry(TdcTools tdcTools,
                            DmhTrackDataTools dmhTrackDataTools,
                            SkillTools skillTools,
                            TmeRadarTools tmeRadarTools,
                            DouyinMonitorTools douyinMonitorTools,
                            CopyrightKpiTools copyrightKpiTools,
                            NeteaseCrawlerTools neteaseCrawlerTools,
                            QishuiTools qishuiTools,
                            AccessStatisticsTools accessStatisticsTools,
                            DmhWhitelistTools dmhWhitelistTools,
                            DashiTrackTools dashiTrackTools,
                            ChartTools chartTools,
                            TrendHotspotTools trendHotspotTools,
                            TrackMktKpiTools trackMktKpiTools,
                            ShowstartTools showstartTools,
                            ShowCenterTools showCenterTools,
                            MiscTools miscTools,
                            CrawlerTools crawlerTools,
                            SandboxTools sandboxTools,
                            WebSearchTools webSearchTools,
                            DbQueryTools dbQueryTools,
                            TableExploreTools tableExploreTools,
                            DocumentTools documentTools,
                            UserProfileMemoryTools userProfileMemoryTools,
                            DynamicToolService dynamicToolService,
                            ToolExecutionProperties toolProperties,
                            ToolRegistryStore toolRegistryStore,
                            EmbeddingModel embeddingModel) {
        this.tdcTools = tdcTools;
        this.dmhTrackDataTools = dmhTrackDataTools;
        this.skillTools = skillTools;
        this.tmeRadarTools = tmeRadarTools;
        this.douyinMonitorTools = douyinMonitorTools;
        this.copyrightKpiTools = copyrightKpiTools;
        this.neteaseCrawlerTools = neteaseCrawlerTools;
        this.qishuiTools = qishuiTools;
        this.accessStatisticsTools = accessStatisticsTools;
        this.dmhWhitelistTools = dmhWhitelistTools;
        this.dashiTrackTools = dashiTrackTools;
        this.chartTools = chartTools;
        this.trendHotspotTools = trendHotspotTools;
        this.trackMktKpiTools = trackMktKpiTools;
        this.showstartTools = showstartTools;
        this.showCenterTools = showCenterTools;
        this.miscTools = miscTools;
        this.crawlerTools = crawlerTools;
        this.sandboxTools = sandboxTools;
        this.webSearchTools = webSearchTools;
        this.dbQueryTools = dbQueryTools;
        this.tableExploreTools = tableExploreTools;
        this.documentTools = documentTools;
        this.userProfileMemoryTools = userProfileMemoryTools;
        this.dynamicToolService = dynamicToolService;
        this.toolProperties = toolProperties;
        this.toolRegistryStore = toolRegistryStore;
        this.embeddingModel = embeddingModel;
    }

    /**
     * 按预设装配聊天工具（Hybrid 分层挂载）。
     *
     * <p>两层结构：
     * <ol>
     *   <li><b>直挂层</b>：{@code ai.tdc.tool.direct-mount-tools} 白名单内的高频静态工具
     *       直接挂载真实 schema，模型可原生调用，省一轮 search_tools 交互；</li>
     *   <li><b>元工具层</b>：白名单外的全部工具（含动态权限工具）通过
     *       search_tools / call_tool 按需检索调用，避免数百个 schema 撑爆上下文。</li>
     * </ol>
     * 直挂工具同时保留在目录中，call_tool 仍可按名调用（双通道幂等）。</p>
     */
    public List<ToolCallback> resolveTools(Authentication authentication, ChatRuntimePreset preset) {
        List<ToolCallback> staticCallbacks =
            preset.enableStaticTools() ? collectStaticCallbacks() : List.of();

        // 研究工具（联网搜索/数据库直查）仅在深度思考（deep-research）预设下挂载，
        // 普通模式不进直挂白名单也不进工具目录，模型不可见
        if (preset.enableResearchTools()) {
            staticCallbacks = concat(staticCallbacks, collectResearchCallbacks());
        }

        List<ToolCallback> dynamicCallbacks =
            preset.enableDynamicTools() && authentication != null
                ? dynamicToolService.getToolCallbacksForUser(authentication)
                : List.of();

        if (staticCallbacks.isEmpty() && dynamicCallbacks.isEmpty()) {
            return List.of();
        }

        // 白名单内的高频工具直接挂载，模型可原生调用
        List<ToolCallback> directMountCallbacks = pickDirectMountCallbacks(staticCallbacks);

        // 注册中心静态描述覆盖：静态工具不进注册中心，覆盖恒为空（纯注解描述兜底）
        Map<String, String> descriptionOverrides = Map.of();

        // 目录仍包含全部工具（含直挂），长尾工具靠元工具检索调用
        ToolCatalog catalog = new ToolCatalog(staticCallbacks, dynamicCallbacks, descriptionOverrides);

        log.debug("resolveTools: preset={}, directMount={}, catalogSize={}, dynamic={}",
            preset.name(),
            directMountCallbacks.stream().map(c -> c.getToolDefinition().name()).toList(),
            catalog.size(), dynamicCallbacks.size());

        List<ToolCallback> tools = new ArrayList<>(directMountCallbacks.size() + 2);
        tools.addAll(directMountCallbacks);
        tools.add(new ToolSearchMetaTool(catalog, toolRegistryStore, embeddingModel));
        tools.add(new ToolCallMetaTool(catalog));
        return tools;
    }

    /** 不可变列表拼接（研究工具追加到静态工具末尾） */
    private List<ToolCallback> concat(List<ToolCallback> base, List<ToolCallback> extra) {
        List<ToolCallback> merged = new ArrayList<>(base.size() + extra.size());
        merged.addAll(base);
        merged.addAll(extra);
        return merged;
    }

    /** 从静态工具中挑出白名单内的高频工具（保持定义顺序，便于日志与排查稳定） */
    private List<ToolCallback> pickDirectMountCallbacks(List<ToolCallback> staticCallbacks) {
        Set<String> allowlist = new HashSet<>(toolProperties.getDirectMountTools());
        if (allowlist.isEmpty()) {
            return List.of();
        }

        List<ToolCallback> picked = new ArrayList<>();
        for (ToolCallback callback : staticCallbacks) {
            if (allowlist.contains(callback.getToolDefinition().name())) {
                picked.add(callback);
            }
        }
        return picked;
    }

    /** 收集全部静态工具回调（21 个业务 *Tools bean，不含研究工具） */
    private List<ToolCallback> collectStaticCallbacks() {
        List<ToolCallback> callbacks = new ArrayList<>();
        for (Object toolBean : Arrays.asList(
                tdcTools, dmhTrackDataTools, skillTools, tmeRadarTools,
                douyinMonitorTools, copyrightKpiTools, neteaseCrawlerTools, dashiTrackTools,
                chartTools, trendHotspotTools, trackMktKpiTools, showstartTools, showCenterTools,
                miscTools, crawlerTools, sandboxTools, documentTools,
                qishuiTools, accessStatisticsTools, dmhWhitelistTools, userProfileMemoryTools)) {
            callbacks.addAll(Arrays.asList(ToolCallbacks.from(toolBean)));
        }
        return callbacks;
    }

    /** 收集研究工具回调（联网搜索 + 数据库直查 + 表探索三件套），仅深度思考预设挂载 */
    private List<ToolCallback> collectResearchCallbacks() {
        List<ToolCallback> callbacks = new ArrayList<>();
        callbacks.addAll(Arrays.asList(ToolCallbacks.from(webSearchTools)));
        callbacks.addAll(Arrays.asList(ToolCallbacks.from(dbQueryTools)));
        callbacks.addAll(Arrays.asList(ToolCallbacks.from(tableExploreTools)));
        return callbacks;
    }

    /**
     * 全部注解工具回调（静态 + 研究三件套），接口覆盖率周校验的数据源。
     *
     * <p>静态工具不进注册中心（将逐步被 center-data 接口替代），
     * 本方法仅供 listRegisteredToolNames 做覆盖率比对，清单唯一来源保持在本类。</p>
     */
    public List<ToolCallback> listAllAnnotatedCallbacks() {
        List<ToolCallback> all = collectStaticCallbacks();
        all.addAll(collectResearchCallbacks());
        return all;
    }

    /**
     * 全部静态 + 研究工具的注册名集合（接口覆盖率周校验用）。
     *
     * <p>返回 ChatToolRegistry 实际会装配的全部工具名，
     * 供覆盖率任务与 tool 包内 @Tool 方法声明做差集比对。</p>
     */
    public Set<String> listRegisteredToolNames() {
        Set<String> names = new HashSet<>();
        for (ToolCallback callback : listAllAnnotatedCallbacks()) {
            names.add(callback.getToolDefinition().name());
        }
        return names;
    }
}
