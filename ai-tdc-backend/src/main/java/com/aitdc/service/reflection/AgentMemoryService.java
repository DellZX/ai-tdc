package com.aitdc.service.reflection;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.aitdc.mapper.AgentMemoryMapper;
import com.aitdc.model.AgentMemory;

/**
 * Agent 经验规则服务：自省沉淀写入、审核流转、system prompt 注入。
 *
 * <p>闭环链路：每日自省产出经验规则草稿 → 管理页人工采纳（draft→active）
 * → 构建对话 system prompt 时注入全部 active 规则 → AI 按"触发条件"直接执行。</p>
 *
 * @author ai-tdc
 * @date 2026-09-15
 */
@Service
public class AgentMemoryService {

    private static final Logger log = LoggerFactory.getLogger(AgentMemoryService.class);

    /** 注入 system prompt 的规则条数上限（控制 token） */
    private static final int MAX_PROMPT_RULES = 10;

    private final AgentMemoryMapper agentMemoryMapper;
    private final JdbcTemplate aiTdcJdbcTemplate;
    /** 惰性自愈 materials 列的幂等标志 */
    private final AtomicBoolean materialsColumnReady = new AtomicBoolean(false);

    public AgentMemoryService(AgentMemoryMapper agentMemoryMapper,
                              @Qualifier("aiTdcJdbcTemplate") JdbcTemplate aiTdcJdbcTemplate) {
        this.agentMemoryMapper = agentMemoryMapper;
        this.aiTdcJdbcTemplate = aiTdcJdbcTemplate;
    }

    /**
     * 惰性自愈: 为 ai_td_agent_memory 补齐 materials 列（老库幂等补列，兼容新建库）。
     */
    private void ensureMaterialsColumn() {
        if (materialsColumnReady.get()) {
            return;
        }
        try {
            aiTdcJdbcTemplate.execute(
                "ALTER TABLE ai_td_agent_memory ADD COLUMN IF NOT EXISTS materials TEXT");
            materialsColumnReady.set(true);
        } catch (Exception error) {
            log.warn("Ensure ai_td_agent_memory materials column failed: {}", error.getMessage());
        }
    }

    /** 按状态查询（管理页展示） */
    public List<AgentMemory> listByStatus(String status) {
        return agentMemoryMapper.selectByStatus(status);
    }

    /** 查询全部未废弃规则（draft + active，管理页默认列表） */
    public List<AgentMemory> listByStatusAll() {
        return agentMemoryMapper.selectAllActive();
    }

    /** 新增经验规则草稿（管理页手动创建，无素材，按标题查重） */
    public boolean createDraft(String title, String content, String triggerDesc, Long sourceReportId) {
        return createDraft(title, content, triggerDesc, sourceReportId, null);
    }

    /**
     * 新增经验规则草稿（自省沉淀与管理页手动创建共用，按标题查重）。
     *
     * @param materials 对话证据素材 JSON（自省沉淀时携带，周度升级 Skill 的原料；可为空）
     */
    public boolean createDraft(String title, String content, String triggerDesc,
                               Long sourceReportId, String materials) {
        ensureMaterialsColumn();
        if (agentMemoryMapper.selectByTitle(title) != null) {
            return false;
        }
        AgentMemory record = new AgentMemory();
        record.setTitle(title);
        record.setContent(content);
        record.setTriggerDesc(triggerDesc);
        record.setStatus(AgentMemory.STATUS_DRAFT);
        record.setSourceReportId(sourceReportId);
        record.setMaterials(materials);
        agentMemoryMapper.insert(record);
        return true;
    }

    /** 采纳草稿（draft→active），采纳后注入 system prompt */
    public boolean adopt(Long id) {
        return transition(id, AgentMemory.STATUS_DRAFT, AgentMemory.STATUS_ACTIVE);
    }

    /** 废弃规则（active/draft→archived），废弃后不再注入 */
    public boolean archive(Long id) {
        return transition(id, null, AgentMemory.STATUS_ARCHIVED);
    }

    /** 删除草稿（仅草稿可物理删除） */
    public boolean deleteDraft(Long id) {
        AgentMemory existing = agentMemoryMapper.selectById(id);
        if (existing == null || !AgentMemory.STATUS_DRAFT.equals(existing.getStatus())) {
            return false;
        }
        return agentMemoryMapper.deleteById(id) > 0;
    }

    /**
     * 构建注入 system prompt 的经验规则段。
     *
     * @return 规则段文本；无生效规则时返回 null
     */
    public String buildPromptSegment() {
        List<AgentMemory> rules = agentMemoryMapper.selectByStatus(AgentMemory.STATUS_ACTIVE);
        if (rules.isEmpty()) {
            return null;
        }

        StringBuilder segment = new StringBuilder();
        int count = 0;
        for (AgentMemory rule : rules) {
            if (count >= MAX_PROMPT_RULES) {
                break;
            }
            segment.append("- ").append(rule.getTitle()).append("：").append(rule.getContent());
            if (rule.getTriggerDesc() != null && !rule.getTriggerDesc().isBlank()) {
                segment.append("（触发条件：").append(rule.getTriggerDesc()).append("）");
            }
            segment.append("\n");
            count++;
        }
        return segment.toString();
    }

    /** 状态流转：校验当前状态合法后流转 */
    private boolean transition(Long id, String expectedStatus, String targetStatus) {
        AgentMemory existing = agentMemoryMapper.selectById(id);
        if (existing == null) {
            return false;
        }
        if (expectedStatus != null && !expectedStatus.equals(existing.getStatus())) {
            return false;
        }
        return agentMemoryMapper.updateStatus(id, targetStatus) > 0;
    }
}
