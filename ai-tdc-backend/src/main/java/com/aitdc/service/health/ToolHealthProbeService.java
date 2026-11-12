package com.aitdc.service.health;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.aitdc.client.TdcApiClient;
import com.aitdc.context.AuthContextHolder;
import com.aitdc.dto.ToolApiResponse;
import com.aitdc.dto.ToolHealthRecord;
import com.aitdc.dto.ToolRegistryEntry;
import com.aitdc.model.HttpMethod;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 工具可用性探活（元数据回归）。
 *
 * <p>解决的问题：注册表里存在"检索能命中、调用必失败"的僵尸接口
 * （典型如网关接口缺 project 上下文报 Project cannot be blank）。
 * 每天抽样用 page_size=1 真实调用一次，把结论落到 ai_td_tool_health，
 * 管理页可按异常排序排查，避免模型反复试错。</p>
 *
 * <p>探活只选 GET + 分页参数的工具，单次只取 1 条，对业务库压力可忽略。</p>
 *
 * @author ai-tdc
 * @date 2026-11-12
 */
@Service
public class ToolHealthProbeService {

    private static final Logger log = LoggerFactory.getLogger(ToolHealthProbeService.class);

    /** 单轮探活条数：太小覆盖慢，太大拉长任务耗时 */
    private static final int PROBE_BATCH_SIZE = 30;

    /** 业务上下文缺失类错误的特征词，命中直接判不可用（重试无意义） */
    private static final String PROJECT_MISSING_MARK = "Project cannot be blank";

    /** Spring 对 GET 缺必填参数的固定报错片段，命中说明是探活没带业务参数的假阴性 */
    private static final String REQUIRED_PARAM_MARK = "is not present";

    private static final int ERROR_MSG_MAX_LENGTH = 300;

    private final ToolHealthStore toolHealthStore;

    private final TdcApiClient tdcApiClient;

    public ToolHealthProbeService(ToolHealthStore toolHealthStore, TdcApiClient tdcApiClient) {
        this.toolHealthStore = toolHealthStore;
        this.tdcApiClient = tdcApiClient;
    }

    /** 每天 04:30 探活一批（错开 03:00 自省与 02:00 建议词任务） */
    @Scheduled(cron = "0 30 4 * * *")
    public void probeDaily() {
        try {
            Map<String, Object> summary = probe(PROBE_BATCH_SIZE);
            log.info("tool health probe finished: {}", summary);
        } catch (Exception e) {
            // 定时任务异常不向外抛，避免调度线程退出
            log.error("tool health probe failed", e);
        }
    }

    /**
     * 执行一轮探活。
     *
     * @param limit 本轮探活条数
     * @return 探活摘要（total/healthy/unavailable/noPermission/contextMissing/paramMissing/error/skipped）
     */
    public Map<String, Object> probe(int limit) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("total", 0);
        summary.put("healthy", 0);
        summary.put("unavailable", 0);
        summary.put("noPermission", 0);
        summary.put("contextMissing", 0);
        summary.put("paramMissing", 0);
        summary.put("error", 0);

        // 无任何登录态时调用会全部 401，先跳过避免脏数据：
        // 定时任务线程两个上下文都为空；手动 HTTP 触发时 TdcApiClient 会从请求头回退取认证信息
        if (AuthContextHolder.getBearerToken() == null
                && AuthContextHolder.getUserEmail() == null
                && !hasRequestAuth()) {
            summary.put("skipped", "无登录上下文（定时任务需配置探活账号 token）");
            return summary;
        }

        List<ToolRegistryEntry> targets = toolHealthStore.listProbeTargets(limit);
        for (ToolRegistryEntry target : targets) {
            ToolHealthRecord record = probeOne(target);
            toolHealthStore.upsert(record);

            summary.put("total", (Integer) summary.get("total") + 1);
            String counterKey = switch (record.getStatus()) {
                case "healthy" -> "healthy";
                case "no_permission" -> "noPermission";
                case "unavailable" -> "unavailable";
                case "context_missing" -> "contextMissing";
                case "param_missing" -> "paramMissing";
                default -> "error";
            };
            summary.put(counterKey, (Integer) summary.get(counterKey) + 1);
        }
        return summary;
    }

    /** 当前线程是否为携带登录态的 HTTP 请求（Authorization 或 X-User-Email 头，与 TdcApiClient 回退逻辑对齐） */
    private boolean hasRequestAuth() {
        ServletRequestAttributes attributes =
            (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return false;
        }
        HttpServletRequest request = attributes.getRequest();
        return request.getHeader("Authorization") != null
            || request.getHeader("X-User-Email") != null;
    }

    /** 单条探活：GET + page_size/limit=1，按结果分类 */
    private ToolHealthRecord probeOne(ToolRegistryEntry target) {
        ToolHealthRecord record = new ToolHealthRecord();
        record.setApiId(target.getApiId());
        record.setToolName(target.getToolName());
        record.setPath(target.getPath());

        long start = System.currentTimeMillis();
        try {
            ToolApiResponse response = tdcApiClient.exchangeForTool(HttpMethod.GET,
                normalizePath(target.getPath()), buildProbeParams(target), null);
            record.setLatencyMs((int) (System.currentTimeMillis() - start));

            String text = response.text() == null ? "" : response.text();
            if (text.contains(PROJECT_MISSING_MARK)) {
                // 网关上下文参数（project）缺失：探活无法判定的假阴性，非接口故障
                record.setStatus("context_missing");
                record.setErrorMsg(truncate(text));
            } else {
                record.setStatus("healthy");
            }
        } catch (HttpStatusCodeException e) {
            record.setLatencyMs((int) (System.currentTimeMillis() - start));
            record.setHttpStatus(e.getStatusCode().value());
            record.setErrorMsg(truncate(e.getResponseBodyAsString()));
            String body = record.getErrorMsg() == null ? "" : record.getErrorMsg();

            if (e.getStatusCode().value() == 401 || e.getStatusCode().value() == 403) {
                // 401/403 是权限问题不是接口故障，单独标记避免误判
                record.setStatus("no_permission");
            } else if (body.contains(REQUIRED_PARAM_MARK)) {
                // 探活只带 page_size/limit，没带 start/keyword 等必填业务参数：假阴性，非接口故障
                record.setStatus("param_missing");
            } else if (e.getStatusCode().value() == 422 && body.contains(PROJECT_MISSING_MARK)) {
                // 结算/使用量类接口需网关上下文参数（project）：假阴性，非接口故障
                record.setStatus("context_missing");
            } else {
                record.setStatus("unavailable");
            }
        } catch (Exception e) {
            record.setLatencyMs((int) (System.currentTimeMillis() - start));
            record.setStatus("error");
            record.setErrorMsg(truncate(e.getMessage()));
        }
        return record;
    }

    /** 探活参数：优先 page_size=1，其次 limit=1（两者都没有的目标不会被选中） */
    private Map<String, String> buildProbeParams(ToolRegistryEntry target) {
        Map<String, String> params = new java.util.LinkedHashMap<>();
        Map<String, String> paramDesc = target.getParamDesc();
        if (paramDesc != null && paramDesc.containsKey("page_size")) {
            params.put("page_size", "1");
        } else if (paramDesc != null && paramDesc.containsKey("limit")) {
            params.put("limit", "1");
        }
        return params;
    }

    /** 去掉 /center-data 前缀（TdcApiClient baseUrl 已包含），与动态工具调用保持一致 */
    private String normalizePath(String pattern) {
        String path = pattern == null ? "" : pattern.trim();
        if (path.startsWith("/center-data")) {
            path = path.substring("/center-data".length());
        }
        return path.startsWith("/") ? path : "/" + path;
    }

    private String truncate(String text) {
        if (text == null) {
            return null;
        }
        return text.length() <= ERROR_MSG_MAX_LENGTH
            ? text : text.substring(0, ERROR_MSG_MAX_LENGTH) + "...";
    }
}
