package com.aitdc.service.fab;

import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.aitdc.dto.FabActionSaveRequest;
import com.aitdc.mapper.FabActionMapper;
import com.aitdc.model.FabAction;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 悬浮球功能点配置服务。
 *
 * <p>悬浮球环形功能点的读与写：读对所有登录用户开放（只返回启用的），
 * 写（增删改）仅限拥有 ai-tdc:fab-manage 权限码或 admin 角色的用户，
 * 权限判定在 Controller 层完成，本类只做业务校验与落库。</p>
 *
 * @author ai-tdc
 * @date 2026-10-21
 */
@Service
public class FabActionService {

    private static final Logger log = LoggerFactory.getLogger(FabActionService.class);

    /**
     * ai_session 类型允许配置的预设白名单（与 ChatRequest 的 preset 正则保持一致）。
     * 新增预设时两处同步修改。
     */
    private static final Set<String> ALLOWED_PRESETS = Set.of(
            "chat-standard", "chat-restricted", "deep-research",
            "rag-debug", "eval-replay", "requirement-mining");

    private final FabActionMapper fabActionMapper;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public FabActionService(FabActionMapper fabActionMapper) {
        this.fabActionMapper = fabActionMapper;
    }

    /** 悬浮球展示列表：仅启用项 */
    public List<FabAction> listEnabled() {
        return fabActionMapper.selectEnabled();
    }

    /** 管理列表：全部未删除项（含停用） */
    public List<FabAction> listAll() {
        return fabActionMapper.selectAll();
    }

    /** 新增/编辑共用：action_key 唯一性 + action_config 结构校验后落库 */
    public FabAction save(FabActionSaveRequest request) {
        String actionConfig = normalizeAndValidateConfig(request);
        FabAction existing = fabActionMapper.selectByKey(request.actionKey());
        if (request.id() == null) {
            if (existing != null) {
                throw new IllegalArgumentException("actionKey 已存在: " + request.actionKey());
            }
            FabAction action = buildAction(request, actionConfig);
            fabActionMapper.insert(action);
            log.info("FabAction created: key={}, type={}", request.actionKey(), request.actionType());
            return action;
        }

        // 编辑：actionKey 只要不与其他条目冲突即可（自己保持原名合法）
        if (existing != null && !existing.getId().equals(request.id())) {
            throw new IllegalArgumentException("actionKey 已被其他功能点占用: " + request.actionKey());
        }
        FabAction action = buildAction(request, actionConfig);
        action.setId(request.id());
        if (fabActionMapper.update(action) == 0) {
            throw new IllegalArgumentException("功能点不存在或已删除: id=" + request.id());
        }
        log.info("FabAction updated: id={}, key={}", request.id(), request.actionKey());
        return action;
    }

    /** 逻辑删除 */
    public void delete(Long id) {
        if (fabActionMapper.softDelete(id) == 0) {
            throw new IllegalArgumentException("功能点不存在或已删除: id=" + id);
        }
        log.info("FabAction deleted: id={}", id);
    }

    /** 校验 actionConfig 合法性并规范化（空串归一为 null），返回可用于落库的 JSON 字符串 */
    private String normalizeAndValidateConfig(FabActionSaveRequest request) {
        String config = request.actionConfig();
        if (config == null || config.isBlank()) {
            return null;
        }
        JsonNode node;
        try {
            node = objectMapper.readTree(config);
        } catch (Exception e) {
            throw new IllegalArgumentException("actionConfig 不是合法的 JSON");
        }
        if (!node.isObject()) {
            throw new IllegalArgumentException("actionConfig 必须是 JSON 对象");
        }

        // ai_session 必须带合法 preset：前端点击功能点后用它作为会话预设
        if (FabAction.TYPE_AI_SESSION.equals(request.actionType())) {
            String preset = node.path("preset").asText("");
            if (preset.isBlank() || !ALLOWED_PRESETS.contains(preset)) {
                throw new IllegalArgumentException(
                        "ai_session 类型的 actionConfig.preset 必须是: " + String.join(" / ", ALLOWED_PRESETS));
            }
            if (node.path("openingMessage").asText("").isBlank()) {
                throw new IllegalArgumentException("ai_session 类型的 actionConfig.openingMessage 不能为空");
            }
        }
        // link 类型必须有 url
        if (FabAction.TYPE_LINK.equals(request.actionType())
                && node.path("url").asText("").isBlank()) {
            throw new IllegalArgumentException("link 类型的 actionConfig.url 不能为空");
        }
        // human_bridge 必须带开场白与拉群目标人（缺目标人建群无意义）
        if (FabAction.TYPE_HUMAN_BRIDGE.equals(request.actionType())) {
            if (node.path("openingMessage").asText("").isBlank()) {
                throw new IllegalArgumentException("human_bridge 类型的 actionConfig.openingMessage 不能为空");
            }
            JsonNode targets = node.path("targetUserEmails");
            if (!targets.isArray() || targets.isEmpty()) {
                throw new IllegalArgumentException("human_bridge 类型的 actionConfig.targetUserEmails 不能为空（拉群目标人邮箱数组）");
            }
        }
        return config;
    }

    /** 由请求构建实体（id/审计字段由调用方或数据库补齐） */
    private FabAction buildAction(FabActionSaveRequest request, String actionConfig) {
        FabAction action = new FabAction();
        action.setActionKey(request.actionKey());
        action.setName(request.name());
        action.setIcon(request.icon());
        action.setColor(request.color());
        action.setActionType(request.actionType());
        action.setActionConfig(actionConfig);
        action.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
        action.setEnabled(Boolean.FALSE.equals(request.enabled()) ? 0 : 1);
        return action;
    }
}
