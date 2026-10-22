package com.aitdc.service.mcp;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Service;

import com.aitdc.client.TdcApiClient;
import com.aitdc.dto.ApiEndpointMetadata;
import com.aitdc.dto.ApiParamMetadata;
import com.aitdc.dto.PermittedApiSnapshot;
import com.aitdc.dto.ToolRegistryEntry;
import com.aitdc.mcp.tool.DynamicApiToolCallback;
import com.aitdc.model.HttpMethod;
import com.aitdc.service.document.ChatAttachmentService;

/**
 * 动态工具服务：运行时完全只读 PG 注册中心（ai_td_tool_registry）。
 *
 * <p>调用定义（tool_name/path/http_method + AI 生成/人工精修的 description/param_desc）
 * 与权限判定数据（operation_names，每小时同步自 backend_api → operation 权限链）
 * 全部在注册中心条目上，本服务不再查 MySQL backend_api——
 * 对 center-data 业务接口的调用与 center-data 侧 api 表完全隔离。</p>
 *
 * <p>权限过滤口径与旧链一致：用户 authorities 与条目关联的任一 operation 名
 * 交集命中即放行；operation_names 为空的条目视为无权限（不下发）。</p>
 *
 * <p>缓存策略：
 * <ul>
 *   <li><b>权限快照 5 分钟 TTL</b>：userId → {@link PermittedApiSnapshot}，
 *       读取时校验 loadedAtMillis，超时自动重算。权限变更最迟 5 分钟生效，
 *       或由管理端 refresh 端点调用 {@link #invalidateAllCache()} 立即生效。</li>
 * </ul>
 * callback 按请求构建（构造为毫秒级字符串拼接 + 正则解析，无缓存必要）。</p>
 *
 * @author ai-tdc
 * @date 2026-07-15
 */
@Service
public class DynamicToolService {

    private static final Logger log = LoggerFactory.getLogger(DynamicToolService.class);

    /** 权限快照 TTL：5 分钟。超时后下次访问自动重算 */
    private static final long PERMITTED_SNAPSHOT_TTL_MS = 5 * 60 * 1000L;

    private final TdcApiClient tdcApiClient;
    private final ApiMetadataService apiMetadataService;
    private final ToolRegistryStore toolRegistryStore;
    private final ChatAttachmentService attachmentService;

    /** userId -> 权限快照（带加载时间戳，读取时做 TTL 判定） */
    private final Map<Integer, PermittedApiSnapshot> permittedSnapshotCache = new ConcurrentHashMap<>();

    public DynamicToolService(TdcApiClient tdcApiClient,
                               ApiMetadataService apiMetadataService,
                               ToolRegistryStore toolRegistryStore,
                               ChatAttachmentService attachmentService) {
        this.tdcApiClient = tdcApiClient;
        this.apiMetadataService = apiMetadataService;
        this.toolRegistryStore = toolRegistryStore;
        this.attachmentService = attachmentService;
    }

    /**
     * 为当前用户生成动态工具回调列表。
     *
     * @param authentication 当前认证信息
     * @return 用户有权限的注册中心条目对应的 ToolCallback 列表
     */
    public List<ToolCallback> getToolCallbacksForUser(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return List.of();
        }

        PermittedApiSnapshot snapshot = getPermittedSnapshot(authentication);
        // 逐条构建 callback（注册中心描述/param_desc 已在 callback 构造时注入，无需包装层）
        return buildCallbacks(snapshot.entries());
    }

    /**
     * 为当前用户生成「页面关联接口」的动态工具回调：在用户有权限的条目里
     * 过滤出 path 命中页面映射集合的条目（页面级接口定位直挂）。
     *
     * @param authentication 当前认证信息
     * @param apiPaths 页面映射解析出的接口 path 集合；空集合返回空列表
     * @return 页面关联且用户有权限的条目对应 ToolCallback 列表
     */
    public List<ToolCallback> getToolCallbacksForUserByPaths(Authentication authentication,
                                                             Set<String> apiPaths) {
        if (authentication == null || !authentication.isAuthenticated()
                || apiPaths == null || apiPaths.isEmpty()) {
            return List.of();
        }

        PermittedApiSnapshot snapshot = getPermittedSnapshot(authentication);
        List<ToolRegistryEntry> pageEntries = new ArrayList<>();
        for (ToolRegistryEntry entry : snapshot.entries()) {
            if (apiPaths.contains(entry.getPath())) {
                pageEntries.add(entry);
            }
        }
        return buildCallbacks(pageEntries);
    }

    /**
     * 读取用户权限快照（带 5 分钟 TTL）：userId 不可解析时退化为实时计算（不缓存）。
     */
    private PermittedApiSnapshot getPermittedSnapshot(Authentication authentication) {
        Integer userId = extractUserId(authentication);
        PermittedApiSnapshot snapshot = userId == null ? null : permittedSnapshotCache.get(userId);
        if (snapshot != null && isSnapshotExpired(snapshot)) {
            permittedSnapshotCache.remove(userId);
            snapshot = null;
        }
        if (snapshot == null) {
            snapshot = new PermittedApiSnapshot(
                resolvePermittedEntries(authentication), System.currentTimeMillis());
            if (userId != null) {
                permittedSnapshotCache.put(userId, snapshot);
            }
        }
        return snapshot;
    }

    /** 逐条构建 callback（http_method 非法等异常条目跳过） */
    private List<ToolCallback> buildCallbacks(List<ToolRegistryEntry> entries) {
        List<ToolCallback> callbacks = new ArrayList<>(entries.size());
        for (ToolRegistryEntry entry : entries) {
            ToolCallback callback = buildCallback(entry);
            if (callback != null) {
                callbacks.add(callback);
            }
        }
        return callbacks;
    }

    /**
     * 失效指定用户的权限快照（权限变更时可主动调用；主要机制仍是 TTL 自动过期）。
     */
    public void invalidateUserCache(Integer userId) {
        if (userId != null) {
            permittedSnapshotCache.remove(userId);
        }
    }

    /**
     * 手动刷新入口：清空全部权限快照，下次访问全部重算。
     * 供管理端 refresh 端点调用（改库/改权限后立即生效，不必等 TTL）。
     */
    public void invalidateAllCache() {
        int cleared = permittedSnapshotCache.size();
        permittedSnapshotCache.clear();
        log.info("动态工具权限快照已手动刷新: 清除 {} 个用户快照", cleared);
    }

    private Integer extractUserId(Authentication authentication) {
        Object principal = authentication.getPrincipal();
        // 兼容常见 principal 形式：Integer / Number / 其他（暂返回 null）
        if (principal instanceof Integer id) {
            return id;
        }
        if (principal instanceof Number num) {
            return num.intValue();
        }
        return null;
    }

    /** 快照是否超时：TTL 机制的核心判定，过期即重算 */
    private boolean isSnapshotExpired(PermittedApiSnapshot snapshot) {
        return System.currentTimeMillis() - snapshot.loadedAtMillis() > PERMITTED_SNAPSHOT_TTL_MS;
    }

    /**
     * 按当前 authentication 计算用户有权限的注册中心条目。
     *
     * <p>单次 listEnabled 全量读取（PG，600+ 条内存过滤，毫秒级），
     * 资格判定 + 权限判定均基于条目自身字段完成，零 MySQL 查询。</p>
     */
    private List<ToolRegistryEntry> resolvePermittedEntries(Authentication authentication) {
        Set<String> authoritySet = authentication.getAuthorities().stream()
            .map(GrantedAuthority::getAuthority)
            .collect(Collectors.toSet());

        List<ToolRegistryEntry> permitted = new ArrayList<>();
        for (ToolRegistryEntry entry : toolRegistryStore.listEnabled()) {
            if (!isEntryEligible(entry) || !hasPermission(entry, authoritySet)) {
                continue;
            }
            permitted.add(entry);
        }
        return permitted;
    }

    private boolean isEntryEligible(ToolRegistryEntry entry) {
        if (entry.getPath() == null || entry.getPath().isBlank()) {
            return false;
        }
        // ai-tdc 自身接口不走动态工具（避免循环调用）
        return !entry.getPath().startsWith("/ai-tdc/");
    }

    /**
     * 权限判定：条目 operation_names（逗号分隔，同步自权限链）与用户 authorities 交集。
     * 命中任一关联 operation 即放行；集合为空视为无权限。
     */
    private boolean hasPermission(ToolRegistryEntry entry, Set<String> authoritySet) {
        String operationNames = entry.getOperationNames();
        if (operationNames == null || operationNames.isBlank()) {
            return false;
        }
        for (String name : operationNames.split(",")) {
            if (authoritySet.contains(name.trim())) {
                return true;
            }
        }
        return false;
    }

    private ToolCallback buildCallback(ToolRegistryEntry entry) {
        String methodName = entry.getHttpMethod();
        if (methodName == null || methodName.isBlank()) {
            return null;
        }
        HttpMethod httpMethod;
        try {
            httpMethod = HttpMethod.valueOf(methodName);
        } catch (IllegalArgumentException e) {
            // 同步源 http_method_id 越界/未知值，跳过该条目
            return null;
        }

        // 挂接 center-data 反射元数据：命中则生成精确 params schema，未命中降级开放 schema
        ApiEndpointMetadata metadata = apiMetadataService.findEndpoint(entry.getPath(), httpMethod);
        List<ApiParamMetadata> paramMetadata =
                metadata == null || metadata.params() == null ? List.of() : metadata.params();
        return new DynamicApiToolCallback(entry, httpMethod, tdcApiClient, paramMetadata,
            entry.getParamDesc(), attachmentService);
    }
}
