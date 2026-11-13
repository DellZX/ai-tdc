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
import com.aitdc.mcp.tool.DashboardManageTools;
import com.aitdc.mcp.tool.DashboardWidgetTools;
import com.aitdc.mcp.tool.DataExportTools;
import com.aitdc.mcp.tool.DbQueryTools;
import com.aitdc.mcp.tool.DocumentTools;
import com.aitdc.mcp.tool.FeishuTools;
import com.aitdc.mcp.tool.HumanBridgeTools;
import com.aitdc.mcp.tool.KbSearchTools;
import com.aitdc.mcp.tool.TableExploreTools;
import com.aitdc.mcp.tool.PlatformDictTools;
import com.aitdc.mcp.tool.RequirementTools;
import com.aitdc.mcp.tool.SandboxTools;
import com.aitdc.mcp.tool.SkillTools;
import com.aitdc.mcp.tool.TableExportTools;
import com.aitdc.mcp.tool.TodoTools;
import com.aitdc.mcp.tool.ToolCallMetaTool;
import com.aitdc.mcp.tool.ToolCatalog;
import com.aitdc.mcp.tool.ToolSearchMetaTool;
import com.aitdc.mcp.tool.UserProfileMemoryTools;
import com.aitdc.mcp.tool.WebSearchTools;
import com.aitdc.service.chat.PageApiRelService;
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

    private final SkillTools skillTools;
    private final SandboxTools sandboxTools;
    private final TodoTools todoTools;
    private final KbSearchTools kbSearchTools;
    private final TableExportTools tableExportTools;
    private final WebSearchTools webSearchTools;
    private final DbQueryTools dbQueryTools;
    private final TableExploreTools tableExploreTools;
    private final DocumentTools documentTools;
    private final DataExportTools dataExportTools;
    private final UserProfileMemoryTools userProfileMemoryTools;
    private final PlatformDictTools platformDictTools;
    private final DynamicToolService dynamicToolService;
    private final ToolExecutionProperties toolProperties;
    private final ToolRegistryStore toolRegistryStore;
    private final EmbeddingModel embeddingModel;
    private final RequirementTools requirementTools;
    private final HumanBridgeTools humanBridgeTools;
    private final FeishuTools feishuTools;
    private final PageApiRelService pageApiRelService;
    private final DashboardWidgetTools dashboardWidgetTools;
    private final DashboardManageTools dashboardManageTools;

    public ChatToolRegistry(SkillTools skillTools,
                            SandboxTools sandboxTools,
                            TodoTools todoTools,
                            KbSearchTools kbSearchTools,
                            TableExportTools tableExportTools,
                            WebSearchTools webSearchTools,
                            DbQueryTools dbQueryTools,
                            TableExploreTools tableExploreTools,
                            DocumentTools documentTools,
                            DataExportTools dataExportTools,
                            UserProfileMemoryTools userProfileMemoryTools,
                            PlatformDictTools platformDictTools,
                            DynamicToolService dynamicToolService,
                            ToolExecutionProperties toolProperties,
                            ToolRegistryStore toolRegistryStore,
                            EmbeddingModel embeddingModel,
                            RequirementTools requirementTools,
                            HumanBridgeTools humanBridgeTools,
                            FeishuTools feishuTools,
                            PageApiRelService pageApiRelService,
                            DashboardWidgetTools dashboardWidgetTools,
                            DashboardManageTools dashboardManageTools) {
        this.skillTools = skillTools;
        this.sandboxTools = sandboxTools;
        this.todoTools = todoTools;
        this.kbSearchTools = kbSearchTools;
        this.tableExportTools = tableExportTools;
        this.webSearchTools = webSearchTools;
        this.dbQueryTools = dbQueryTools;
        this.tableExploreTools = tableExploreTools;
        this.documentTools = documentTools;
        this.dataExportTools = dataExportTools;
        this.userProfileMemoryTools = userProfileMemoryTools;
        this.platformDictTools = platformDictTools;
        this.dynamicToolService = dynamicToolService;
        this.toolProperties = toolProperties;
        this.toolRegistryStore = toolRegistryStore;
        this.embeddingModel = embeddingModel;
        this.requirementTools = requirementTools;
        this.humanBridgeTools = humanBridgeTools;
        this.feishuTools = feishuTools;
        this.pageApiRelService = pageApiRelService;
        this.dashboardWidgetTools = dashboardWidgetTools;
        this.dashboardManageTools = dashboardManageTools;
    }

    /**
     * 按预设装配聊天工具（无页面路由的兼容入口）。
     */
    public List<ToolCallback> resolveTools(Authentication authentication, ChatRuntimePreset preset) {
        return resolveTools(authentication, preset, null);
    }

    /**
     * 按预设装配聊天工具（Hybrid 分层挂载）。
     *
     * <p>三层结构：
     * <ol>
     *   <li><b>页面直挂层</b>：携带页面路由且该路由配置了接口映射时，
     *       当前用户有权限的页面关联接口直接挂载真实 schema，模型无需检索即可
     *       原生调用（页面级接口定位，最优先）；</li>
     *   <li><b>直挂层</b>：{@code ai.tdc.tool.direct-mount-tools} 白名单内的高频静态工具
     *       直接挂载真实 schema，模型可原生调用，省一轮 search_tools 交互；</li>
     *   <li><b>元工具层</b>：白名单外的全部工具（含动态权限工具）通过
     *       search_tools / call_tool 按需检索调用，避免数百个 schema 撑爆上下文。</li>
     * </ol>
     * 直挂工具同时保留在目录中，call_tool 仍可按名调用（双通道幂等）。</p>
     */
    public List<ToolCallback> resolveTools(Authentication authentication, ChatRuntimePreset preset,
                                           String pageRoute) {
        List<ToolCallback> staticCallbacks =
            preset.enableStaticTools() ? collectStaticCallbacks() : List.of();

        // 数据库工具（四件套 + 看板提案）与功能权限解耦：全体挂载的会话直接可用，
        // 能查的表由表授权实时决定（isTableVisible 按用户过滤），无权表在工具执行层被拒
        if (preset.enableDbTools()) {
            staticCallbacks = concat(staticCallbacks, collectDbCallbacks());
        }

        // 联网搜索有额外模型开支，仅深度思考（deep-research）预设挂载
        if (preset.enableWebSearch()) {
            staticCallbacks = concat(staticCallbacks, collectWebSearchCallbacks());
        }

        // 需求提交工具（submit_requirement）仅需求澄清（requirement-mining）预设挂载，
        // 该会话工具面刻意收窄为单一出口，防止澄清 agent 乱跑
        if (preset.enableRequirementTools()) {
            staticCallbacks = concat(staticCallbacks, collectRequirementCallbacks());
        }

        // 人工桥接工具（bridge_to_human）仅找人（human-bridge）预设挂载，同样是单一出口
        if (preset.enableHumanBridgeTools()) {
            staticCallbacks = concat(staticCallbacks, collectHumanBridgeCallbacks());
        }

        List<ToolCallback> dynamicCallbacks =
            preset.enableDynamicTools() && authentication != null
                ? dynamicToolService.getToolCallbacksForUser(authentication)
                : List.of();

        // 页面关联接口（用户权限过滤后）直挂：页面级接口定位，模型优先使用
        List<ToolCallback> pageCallbacks = collectPageCallbacks(authentication, preset, pageRoute);

        if (staticCallbacks.isEmpty() && dynamicCallbacks.isEmpty() && pageCallbacks.isEmpty()) {
            return List.of();
        }

        // 白名单内的高频工具直接挂载，模型可原生调用
        List<ToolCallback> directMountCallbacks = pickDirectMountCallbacks(staticCallbacks);

        // 注册中心静态描述覆盖：静态工具不进注册中心，覆盖恒为空（纯注解描述兜底）
        Map<String, String> descriptionOverrides = Map.of();

        // 目录仍包含全部工具（含直挂），长尾工具靠元工具检索调用
        ToolCatalog catalog = new ToolCatalog(staticCallbacks, dynamicCallbacks, descriptionOverrides);

        log.debug("resolveTools: preset={}, pageRoute={}, pageMount={}, directMount={}, catalogSize={}, dynamic={}",
            preset.name(),
            pageRoute,
            pageCallbacks.size(),
            directMountCallbacks.stream().map(c -> c.getToolDefinition().name()).toList(),
            catalog.size(), dynamicCallbacks.size());

        List<ToolCallback> tools = new ArrayList<>(
            pageCallbacks.size() + directMountCallbacks.size() + 3);
        // 页面关联接口最先直挂：与用户当前所在页面最相关，优先于通用高频工具
        tools.addAll(pageCallbacks);
        tools.addAll(directMountCallbacks);
        // 需求提交工具强制直挂：需求澄清会话的唯一出口，不依赖直挂白名单配置，
        // 保证模型无需 search_tools 检索即可原生调用（双通道幂等：目录里同时保留）
        if (preset.enableRequirementTools()) {
            tools.addAll(collectRequirementCallbacks());
        }
        // 人工桥接工具强制直挂（同上：找人会话的唯一出口）
        if (preset.enableHumanBridgeTools()) {
            tools.addAll(collectHumanBridgeCallbacks());
        }
        tools.add(new ToolSearchMetaTool(catalog, toolRegistryStore, embeddingModel));
        tools.add(new ToolCallMetaTool(catalog));
        return tools;
    }

    /**
     * 收集页面关联接口直挂回调：路由 → 映射 path 集合 → 用户权限过滤后构建。
     *
     * <p>仅动态工具预设挂载（预设收窄的会话如需求澄清/找人刻意不引入业务接口）；
     * 页面回调已包含在全量动态回调里，目录无需重复收录。</p>
     */
    private List<ToolCallback> collectPageCallbacks(Authentication authentication,
                                                    ChatRuntimePreset preset,
                                                    String pageRoute) {
        if (pageRoute == null || pageRoute.isBlank()
                || !preset.enableDynamicTools() || authentication == null) {
            return List.of();
        }
        Set<String> apiPaths = pageApiRelService.resolveApiPaths(pageRoute);
        if (apiPaths.isEmpty()) {
            return List.of();
        }
        return dynamicToolService.getToolCallbacksForUserByPaths(authentication, apiPaths);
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

    /** 收集静态 AI 能力工具回调（技能/沙箱/任务清单/大文档检索/分片导出/文档/数据导出/用户记忆/平台字典/飞书协作）；业务工具已全部退役走注册中心动态链路 */
    private List<ToolCallback> collectStaticCallbacks() {
        List<ToolCallback> callbacks = new ArrayList<>();
        for (Object toolBean : Arrays.asList(
                skillTools, sandboxTools, todoTools, kbSearchTools, tableExportTools, documentTools, dataExportTools,
                userProfileMemoryTools, platformDictTools, feishuTools)) {
            callbacks.addAll(Arrays.asList(ToolCallbacks.from(toolBean)));
        }
        return callbacks;
    }

    /** 收集数据库工具回调（表探索三件套 + queryDb + propose_widget 提案 + 看板管理），与功能权限解耦全员挂载 */
    private List<ToolCallback> collectDbCallbacks() {
        List<ToolCallback> callbacks = new ArrayList<>();
        callbacks.addAll(Arrays.asList(ToolCallbacks.from(dbQueryTools)));
        callbacks.addAll(Arrays.asList(ToolCallbacks.from(tableExploreTools)));
        callbacks.addAll(Arrays.asList(ToolCallbacks.from(dashboardWidgetTools)));
        callbacks.addAll(Arrays.asList(ToolCallbacks.from(dashboardManageTools)));
        return callbacks;
    }

    /** 收集联网搜索回调（webSearch，有额外模型开支），仅深度思考预设挂载 */
    private List<ToolCallback> collectWebSearchCallbacks() {
        return Arrays.asList(ToolCallbacks.from(webSearchTools));
    }

    /** 收集需求提交工具回调（submit_requirement 单工具），仅需求澄清预设挂载 */
    private List<ToolCallback> collectRequirementCallbacks() {
        return Arrays.asList(ToolCallbacks.from(requirementTools));
    }

    /** 收集人工桥接工具回调（bridge_to_human 单工具），仅找人预设挂载 */
    private List<ToolCallback> collectHumanBridgeCallbacks() {
        return Arrays.asList(ToolCallbacks.from(humanBridgeTools));
    }

    /**
     * 全部注解工具回调（静态 + 数据库工具 + 联网搜索），接口覆盖率周校验的数据源。
     *
     * <p>静态工具不进注册中心（业务工具已全部退役走注册中心动态链路，仅剩 AI 能力类静态工具），
     * 本方法仅供 listRegisteredToolNames 做覆盖率比对，清单唯一来源保持在本类。</p>
     */
    public List<ToolCallback> listAllAnnotatedCallbacks() {
        List<ToolCallback> all = collectStaticCallbacks();
        all.addAll(collectDbCallbacks());
        all.addAll(collectWebSearchCallbacks());
        return all;
    }

    /**
     * 全部静态 + 数据库工具 + 联网搜索的注册名集合（接口覆盖率周校验用）。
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
