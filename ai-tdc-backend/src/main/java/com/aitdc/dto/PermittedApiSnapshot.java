package com.aitdc.dto;

import java.util.List;

/**
 * 用户动态工具权限快照（注册中心条目维度）。
 *
 * <p>记录快照加载时间戳，供 DynamicToolService 做 TTL 过期判定：
 * 超过 TTL 后下次访问自动重算，用户权限变更最迟在 TTL 内生效，
 * 不再依赖人工调用失效方法（历史版本 invalidateAllCache 全工程零调用，
 * 导致改库/改权限永不生效，只能重启）。</p>
 *
 * <p>快照直接持有注册中心条目（含调用定义 method/path 与权限判定
 * operation_names），运行时全部只读 PG 注册中心，不再查 MySQL backend_api。</p>
 *
 * @param entries        该用户有权限的注册中心条目列表
 * @param loadedAtMillis 快照加载时间戳（System.currentTimeMillis()）
 * @author ai-tdc
 * @date 2026-10-10
 */
public record PermittedApiSnapshot(List<ToolRegistryEntry> entries, long loadedAtMillis) {
}
