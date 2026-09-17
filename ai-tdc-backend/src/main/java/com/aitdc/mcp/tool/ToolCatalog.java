package com.aitdc.mcp.tool;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.ai.tool.ToolCallback;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * 统一工具目录：一次聊天请求内可用的全部工具（静态 + 动态权限工具）的内存索引。
 *
 * <p>解决"工具全量下发导致上下文超限"问题：大模型不再直接看到数百个工具 schema，
 * 而是通过 {@link ToolSearchMetaTool} 检索目录、{@link ToolCallMetaTool} 按名调用。
 * 目录按请求构建，动态工具已由 DynamicToolService 按用户权限过滤，
 * 因此检索与调用天然只覆盖当前用户有权限的工具。</p>
 *
 * <p>检索为轻量词法打分（中文二元组 + 拉丁词），无需向量服务：
 * 得分 = 词元在工具名(权重4)/路径(权重2)/描述(权重1)中的命中加权和。</p>
 *
 * @author ai-tdc
 * @date 2026-08-31
 */
public class ToolCatalog {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 拉丁字母/数字词元（接口路径、英文参数名） */
    private static final Pattern LATIN_TOKEN = Pattern.compile("[a-z0-9]+");

    /** 中文连续段（用于切二元组） */
    private static final Pattern CJK_RUN = Pattern.compile("[\\u4e00-\\u9fa5]+");

    /** 单个词元在某字段的命中次数上限（防超长描述刷分） */
    private static final int MAX_TOKEN_HITS = 3;

    /** 词元权重：工具名最高 */
    private static final int WEIGHT_NAME = 4;
    private static final int WEIGHT_PATH = 2;
    private static final int WEIGHT_DESC = 1;

    /** 整句查询完整命中的加分 */
    private static final int FULL_QUERY_BONUS = 10;

    /**
     * 静态工具类型加权：静态工具（*Tools 注解 bean）带完整 params_schema 与人工描述，
     * 等价接口的动态工具（backend_api 生成）无参数 schema，检索时静态工具应稳定排在前面，
     * 动态工具仅作为未平移接口的兜底。
     */
    private static final int STATIC_TYPE_BONUS = 20;

    private final Map<String, ToolCatalogEntry> entries = new LinkedHashMap<>();

    public ToolCatalog(List<ToolCallback> staticCallbacks, List<ToolCallback> dynamicCallbacks) {
        // 静态工具：元信息直接取 ToolDefinition（schema 留给搜索结果按需下发）
        for (ToolCallback callback : staticCallbacks) {
            var definition = callback.getToolDefinition();
            entries.putIfAbsent(definition.name(), new ToolCatalogEntry(
                definition.name(), "static", null, null, definition.description(), callback));
        }

        // 动态工具：仅接受 DynamicApiToolCallback（含接口路径与方法元信息）
        for (ToolCallback callback : dynamicCallbacks) {
            if (callback instanceof DynamicApiToolCallback dynamic) {
                entries.putIfAbsent(dynamic.getToolName(), new ToolCatalogEntry(
                    dynamic.getToolName(), "dynamic",
                    dynamic.getHttpMethod().name(), dynamic.getApi().getPattern(),
                    dynamic.getToolDescription(), callback));
            }
        }
    }

    /** 目录规模（用于日志与观测） */
    public int size() {
        return entries.size();
    }

    /** 按名查找条目（call_tool 分发用） */
    public ToolCatalogEntry find(String name) {
        return name == null ? null : entries.get(name);
    }

    /**
     * 关键词检索最相关的工具。
     *
     * @param query 业务关键词，支持中文与英文混合，如"监控歌曲 前十"、"dashi monitor"
     * @param limit 返回条数上限
     * @return 按相关度降序的工具条目列表
     */
    public List<ToolCatalogEntry> search(String query, int limit) {
        List<String> tokens = tokenize(query);
        if (tokens.isEmpty()) {
            return List.of();
        }

        String normalizedQuery = normalize(query);
        Map<ToolCatalogEntry, Integer> scores = new LinkedHashMap<>();
        for (ToolCatalogEntry entry : entries.values()) {
            int score = scoreEntry(entry, tokens, normalizedQuery);
            if (score > 0) {
                scores.put(entry, score);
            }
        }

        // 分数降序，同分按名称稳定排序，保证结果顺序一致
        List<ToolCatalogEntry> hits = new ArrayList<>(scores.keySet());
        hits.sort((a, b) -> {
            int cmp = Integer.compare(scores.get(b), scores.get(a));
            return cmp != 0 ? cmp : a.name().compareTo(b.name());
        });

        if (hits.size() > limit) {
            return new ArrayList<>(hits.subList(0, limit));
        }
        return hits;
    }

    /** 计算单个条目的相关度得分 */
    private int scoreEntry(ToolCatalogEntry entry, List<String> tokens, String normalizedQuery) {
        String name = normalize(entry.name());
        String path = entry.path() == null ? "" : normalize(entry.path());
        String desc = entry.description() == null ? "" : normalize(entry.description());

        int score = 0;
        for (String token : tokens) {
            score += WEIGHT_NAME * countHits(name, token);
            score += WEIGHT_PATH * countHits(path, token);
            score += WEIGHT_DESC * countHits(desc, token);
        }

        // 静态工具类型加权：与等价动态工具同时命中时保证静态工具排前
        if ("static".equals(entry.type())) {
            score += STATIC_TYPE_BONUS;
        }

        // 整句完整命中工具名/路径，强相关加分
        if (!normalizedQuery.isEmpty()
                && (name.contains(normalizedQuery) || path.contains(normalizedQuery))) {
            score += FULL_QUERY_BONUS;
        }
        return score;
    }

    /** 统计词元在文本中的出现次数（封顶防刷分） */
    private int countHits(String text, String token) {
        if (text.isEmpty() || token.isEmpty()) {
            return 0;
        }
        int count = 0;
        int idx = text.indexOf(token);
        while (idx >= 0 && count < MAX_TOKEN_HITS) {
            count++;
            idx = text.indexOf(token, idx + token.length());
        }
        return count;
    }

    /**
     * 切词：拉丁/数字词整词切出；中文段切二元组（单字段直接保留单字）。
     * 中文二元组保证"监控歌曲"能命中"监控歌曲列表"类描述。
     */
    private List<String> tokenize(String query) {
        List<String> tokens = new ArrayList<>();
        if (query == null || query.isBlank()) {
            return tokens;
        }
        String lower = query.toLowerCase();

        Matcher latin = LATIN_TOKEN.matcher(lower);
        while (latin.find()) {
            tokens.add(latin.group());
        }

        Matcher cjk = CJK_RUN.matcher(query);
        while (cjk.find()) {
            String run = cjk.group();
            if (run.length() == 1) {
                tokens.add(run);
                continue;
            }
            for (int i = 0; i < run.length() - 1; i++) {
                tokens.add(run.substring(i, i + 2));
            }
        }
        return tokens;
    }

    private String normalize(String text) {
        return text == null ? "" : text.toLowerCase();
    }

    /**
     * 按名调用工具并返回结果。
     *
     * <p>静态工具：params 直接作为方法参数 JSON 转发；
     * 动态工具：组装 {"params":..., "pathParams":...} 交给 DynamicApiToolCallback。</p>
     *
     * @param entry      目标条目（须非空）
     * @param params     查询/请求体参数对象，可空
     * @param pathParams 路径参数对象，可空（仅动态工具使用）
     * @return 工具执行的原始返回
     */
    public String call(ToolCatalogEntry entry, JsonNode params, JsonNode pathParams) {
        if ("static".equals(entry.type())) {
            String input = params != null && params.isObject() ? params.toString() : "{}";
            return entry.callback().call(input);
        }

        // 动态工具：按 DynamicApiToolCallback.call 约定的入参结构组装
        ObjectNode input = MAPPER.createObjectNode();
        if (params != null && params.isObject()) {
            input.set("params", params);
        }
        if (pathParams != null && pathParams.isObject()) {
            input.set("pathParams", pathParams);
        }
        return entry.callback().call(input.toString());
    }
}
