package com.aitdc.service.suggestion;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.aitdc.dto.SuggestionSaveRequest;
import com.aitdc.mapper.ChatHistoryMapper;
import com.aitdc.mapper.SuggestionMapper;
import com.aitdc.model.Suggestion;
import com.aitdc.vo.SuggestionItem;

/**
 * 建议词服务：用户可见池查询（全局词 + 本人专属词）、曝光/点击去重、
 * 按活跃用户逐人生成专属词（50 条滚动淘汰）、管理端 CRUD。
 *
 * <p>词全部来自 ai_td_suggestion 表（source 区分 ops=管理端指定 / ai=按用户生成，
 * user_id 区分 NULL=全局词 / >0=本人专属词），查询纯查表毫秒级返回；
 * 曝光与点击分别记入 Redis 集合（seen TTL 7 天、clicked TTL 30 天），
 * 已点击的词不再返回，曝光过的词尽量不再返回（池子耗尽时放开只排已点击）。</p>
 *
 * <p>禁词黑名单：管理端删除的词（is_deleted=1）视为持久化禁词，生成时不再产出同文词。</p>
 *
 * @author ai-tdc
 * @date 2026-10-27
 */
@Service
public class SuggestionService {

    private static final Logger log = LoggerFactory.getLogger(SuggestionService.class);

    /** 来源：管理端指定 */
    private static final String SOURCE_OPS = "ops";
    /** 来源：定时任务生成 */
    private static final String SOURCE_AI = "ai";

    /** 曝光记录 TTL */
    private static final Duration SEEN_TTL = Duration.ofDays(7);
    /** 点击记录 TTL */
    private static final Duration CLICKED_TTL = Duration.ofDays(30);
    /** 单次返回的建议词上限（首页最多展示 5 条，其余靠换一批轮换） */
    private static final int MAX_RETURN = 5;
    /** 单用户专属池上限（超出触发滚动淘汰） */
    private static final int POOL_CAP = 50;
    /** 定时任务圈定生成用户的活跃窗口（近 N 天有提问即生成） */
    private static final int ACTIVE_USER_LOOKBACK_DAYS = 7;

    private final SuggestionMapper suggestionMapper;
    private final SuggestionAiGenerator suggestionAiGenerator;
    private final ChatHistoryMapper chatHistoryMapper;
    private final StringRedisTemplate stringRedisTemplate;
    private final JdbcTemplate aiTdcJdbc;

    /** user_id 补列自愈是否已确认（避免每次请求重复执行 DDL） */
    private volatile boolean schemaChecked = false;

    public SuggestionService(SuggestionMapper suggestionMapper,
                             SuggestionAiGenerator suggestionAiGenerator,
                             ChatHistoryMapper chatHistoryMapper,
                             StringRedisTemplate stringRedisTemplate,
                             @Qualifier("aiTdcJdbcTemplate") JdbcTemplate aiTdcJdbc) {
        this.suggestionMapper = suggestionMapper;
        this.suggestionAiGenerator = suggestionAiGenerator;
        this.chatHistoryMapper = chatHistoryMapper;
        this.stringRedisTemplate = stringRedisTemplate;
        this.aiTdcJdbc = aiTdcJdbc;
    }

    // ==================== 启动自愈 ====================

    /**
     * ai_td_suggestion 惰性补列：老库不含 user_id，用 ADD COLUMN IF NOT EXISTS 幂等补齐。
     * 失败只告警不抛异常（与 RagService.ensureKbSchemaColumns 同款模式）。
     */
    @EventListener(ApplicationReadyEvent.class)
    public void ensureSchemaColumns() {
        if (schemaChecked) {
            return;
        }
        synchronized (this) {
            if (schemaChecked) {
                return;
            }
            try {
                aiTdcJdbc.execute("ALTER TABLE ai_td_suggestion ADD COLUMN IF NOT EXISTS user_id BIGINT DEFAULT NULL");
                aiTdcJdbc.execute("CREATE INDEX IF NOT EXISTS idx_suggestion_user ON ai_td_suggestion (user_id) WHERE is_deleted = 0");
                schemaChecked = true;
                log.info("ai_td_suggestion 列结构确认/补齐完成");
            } catch (Exception e) {
                log.warn("ai_td_suggestion 补列失败(库权限或连接异常),个性化建议词查询可能报错", e);
            }
        }
    }

    // ==================== 首页查询 ====================

    /**
     * 首页建议词：纯查表（置顶 + 轮换池），只返回全局词 + 本人专属词。
     * 置顶词（is_pinned=1 且未到期）始终返回，不受曝光/点击过滤；
     * 其余词（非置顶运营位 + AI 专属词）进轮换池：优先未曝光未点击，池子耗尽时
     * 放开曝光限制（仍排已点击）随机补足，保证换一批总有变化。
     */
    public List<SuggestionItem> listSuggestions(Integer userId, boolean refresh) {
        Set<String> clicked = loadSet(clickedKey(userId));
        Set<String> seen = loadSet(seenKey(userId));
        List<Suggestion> enabled = suggestionMapper.selectEnabledForUser(userId);
        LocalDateTime now = LocalDateTime.now();

        List<SuggestionItem> pinned = new ArrayList<>();
        List<Suggestion> rotatePool = new ArrayList<>();
        for (Suggestion row : enabled) {
            if (row.getContent() == null) {
                continue;
            }
            if (isPinned(row, now)) {
                pinned.add(new SuggestionItem(row.getId(), row.getContent(),
                    row.getSource(), row.getCapabilityRef(), true));
            } else {
                rotatePool.add(row);
            }
        }

        List<SuggestionItem> rotating = pickRotating(rotatePool, clicked, seen, MAX_RETURN - pinned.size());
        Map<String, SuggestionItem> merged = new LinkedHashMap<>();
        for (SuggestionItem item : pinned) {
            merged.putIfAbsent(item.content(), item);
        }
        for (SuggestionItem item : rotating) {
            merged.putIfAbsent(item.content(), item);
        }
        return merged.values().stream().limit(MAX_RETURN).toList();
    }

    /** 置顶判定：is_pinned=1 且未设到期时间（永久）或到期时间未到 */
    private boolean isPinned(Suggestion row, LocalDateTime now) {
        return Integer.valueOf(1).equals(row.getIsPinned())
            && (row.getPinnedUntil() == null || row.getPinnedUntil().isAfter(now));
    }

    /**
     * 轮换池挑选（非置顶运营位词 + AI 词）：优先未曝光未点击（表序即最新在前）；
     * 未曝光词不足配额一半时视为池子耗尽，放开曝光限制随机打乱（仍排已点击），避免每轮重复。
     */
    private List<SuggestionItem> pickRotating(List<Suggestion> pool, Set<String> clicked,
                                              Set<String> seen, int quota) {
        if (quota <= 0 || pool.isEmpty()) {
            return List.of();
        }
        List<Suggestion> fresh = pool.stream()
            .filter(s -> !clicked.contains(s.getContent()) && !seen.contains(s.getContent()))
            .toList();
        if (fresh.size() < quota / 2) {
            List<Suggestion> relaxed = new ArrayList<>(
                pool.stream().filter(s -> !clicked.contains(s.getContent())).toList());
            Collections.shuffle(relaxed);
            fresh = relaxed;
        }
        return fresh.stream()
            .limit(quota)
            .map(s -> new SuggestionItem(s.getId(), s.getContent(),
                s.getSource(), s.getCapabilityRef(), false))
            .toList();
    }

    // ==================== 定时/手动批量生成入库 ====================

    /**
     * 为近 7 天有提问的活跃用户逐人生成专属建议词并入库（source=ai，user_id=该用户）。
     * 调用方：SuggestionDailyJob（每晚定时）与管理端"立即生成"接口。
     * 流程（按用户循环）：①组装去重集+禁词黑名单 ②LLM 个性化生成（内部校验）③入库 ④超上限滚动淘汰。
     *
     * @return 全部用户合计成功插入的条数
     */
    public int generateForActiveUsers() {
        LocalDateTime end = LocalDateTime.now();
        LocalDateTime start = end.minusDays(ACTIVE_USER_LOOKBACK_DAYS);
        List<Integer> userIds = chatHistoryMapper.selectActiveUserIds(start, end);
        if (userIds.isEmpty()) {
            log.info("suggestion generate skipped, no active users in last {} days", ACTIVE_USER_LOOKBACK_DAYS);
            return 0;
        }

        // 去重集 = 全部未删除词（任意归属）+ 已删除禁词黑名单（删过的词不再再生）
        Set<String> existing = new HashSet<>();
        for (Suggestion row : suggestionMapper.selectAll()) {
            if (row.getContent() != null) {
                existing.add(row.getContent());
            }
        }
        existing.addAll(suggestionMapper.selectDeletedContents());

        int inserted = 0;
        for (Integer userId : userIds) {
            // 单用户失败不影响其他用户
            try {
                inserted += generateAndSaveForUser(userId, existing);
            } catch (Exception e) {
                log.warn("suggestion generate for user failed, userId={}, error={}", userId, e.getMessage());
            }
        }
        log.info("suggestion generate done, users={}, inserted={}", userIds.size(), inserted);
        return inserted;
    }

    /** 为单个用户生成并入库专属词（含超上限滚动淘汰），返回插入条数 */
    private int generateAndSaveForUser(Integer userId, Set<String> existing) {
        List<SuggestionItem> items = suggestionAiGenerator.generateForUser(userId, existing);
        if (items.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (SuggestionItem item : items) {
            try {
                Suggestion row = new Suggestion();
                row.setContent(item.content());
                row.setCapabilityRef(item.toolName());
                row.setSource(SOURCE_AI);
                row.setUserId(userId.longValue());
                row.setIsPinned(0);
                row.setEnabled(1);
                row.setSortOrder(0);
                suggestionMapper.insert(row);
                existing.add(item.content());
                count++;
            } catch (Exception e) {
                log.warn("suggestion insert failed, userId={}, content={}, error={}",
                    userId, item.content(), e.getMessage());
            }
        }
        evictToCap(userId);
        return count;
    }

    /**
     * 滚动淘汰：用户池超过上限时按优先级物理删除 AI 词腾位。
     * 优先淘汰「已曝光未点击」（用户反复见过但不感兴趣）的词，其次最旧的词；
     * 仅淘汰 source=ai 且非置顶的词（运营位词与置顶词不动），淘汰不进禁词黑名单。
     */
    private void evictToCap(Integer userId) {
        int overflow = suggestionMapper.countActiveByUserId(userId) - POOL_CAP;
        if (overflow <= 0) {
            return;
        }
        List<Suggestion> evictable = suggestionMapper.selectEvictableByUserId(userId);
        Set<String> clicked = loadSet(clickedKey(userId));
        Set<String> seen = loadSet(seenKey(userId));

        // 先挑「已曝光未点击」，再按最旧补足
        List<Long> toEvict = new ArrayList<>();
        for (Suggestion row : evictable) {
            if (toEvict.size() >= overflow) {
                break;
            }
            if (seen.contains(row.getContent()) && !clicked.contains(row.getContent())) {
                toEvict.add(row.getId());
            }
        }
        for (Suggestion row : evictable) {
            if (toEvict.size() >= overflow) {
                break;
            }
            if (!toEvict.contains(row.getId())) {
                toEvict.add(row.getId());
            }
        }
        if (!toEvict.isEmpty()) {
            suggestionMapper.deleteByIds(toEvict);
            log.info("suggestion pool evicted, userId={}, evicted={}, overflow={}",
                userId, toEvict.size(), overflow);
        }
    }

    // ==================== 曝光/点击上报 ====================

    /** 曝光（seen）与点击（clicked）写入 Redis 集合；上报失败只记日志不影响主流程 */
    public void recordFeedback(Integer userId, List<String> shownContents, String clickedContent) {
        if (userId == null) {
            return;
        }
        try {
            if (shownContents != null && !shownContents.isEmpty()) {
                stringRedisTemplate.opsForSet()
                    .add(seenKey(userId), shownContents.toArray(String[]::new));
                stringRedisTemplate.expire(seenKey(userId), SEEN_TTL);
            }
            if (clickedContent != null && !clickedContent.isBlank()) {
                stringRedisTemplate.opsForSet().add(clickedKey(userId), clickedContent);
                stringRedisTemplate.expire(clickedKey(userId), CLICKED_TTL);
            }
        } catch (Exception e) {
            log.warn("suggestion feedback failed, userId={}, error={}", userId, e.getMessage());
        }
    }

    // ==================== 管理端 CRUD ====================

    /** 管理列表：全部未删除项（含停用、各用户专属词，区分来源与归属） */
    public List<Suggestion> listAll() {
        return suggestionMapper.selectAll();
    }

    /**
     * 新增/编辑共用：content 唯一性校验 + 置顶换算后落库。
     * 来源约束：新增一律 ops（管理端指定，user_id=NULL 全局词）；编辑保留原 source，管理端不可改写来源。
     */
    public Suggestion save(SuggestionSaveRequest request) {
        String content = request.content().trim();
        LocalDateTime pinnedUntil = resolvePinnedUntil(request);
        Suggestion existing = suggestionMapper.selectByContent(content);

        if (request.id() == null) {
            if (existing != null) {
                throw new IllegalArgumentException("建议词已存在: " + content);
            }
            Suggestion suggestion = buildSuggestion(request, content, pinnedUntil, SOURCE_OPS);
            suggestionMapper.insert(suggestion);
            log.info("Suggestion created: id={}, content={}", suggestion.getId(), content);
            return suggestion;
        }

        // 编辑：content 不能与其他条目冲突（保持自己原名合法）；来源沿用库中原值
        if (existing != null && !existing.getId().equals(request.id())) {
            throw new IllegalArgumentException("建议词已被其他条目占用: " + content);
        }
        Suggestion current = suggestionMapper.selectById(request.id());
        if (current == null) {
            throw new IllegalArgumentException("建议词不存在或已删除: id=" + request.id());
        }
        Suggestion suggestion = buildSuggestion(request, content, pinnedUntil, current.getSource());
        suggestion.setId(request.id());
        if (suggestionMapper.update(suggestion) == 0) {
            throw new IllegalArgumentException("建议词不存在或已删除: id=" + request.id());
        }
        suggestion.setSource(current.getSource());
        log.info("Suggestion updated: id={}, content={}", request.id(), content);
        return suggestion;
    }

    /**
     * 逻辑删除（管理端删除）：删除后该词文本进入禁词黑名单，生成侧不再产出同文词。
     */
    public void delete(Long id) {
        if (suggestionMapper.softDelete(id) == 0) {
            throw new IllegalArgumentException("建议词不存在或已删除: id=" + id);
        }
        log.info("Suggestion deleted: id={}", id);
    }

    /**
     * 置顶到期时间换算：非置顶返回 null；
     * pinnedDays 非空 = 置顶 N 天后自动回落，为空 = 永久置顶（NULL）。
     */
    private LocalDateTime resolvePinnedUntil(SuggestionSaveRequest request) {
        if (!Integer.valueOf(1).equals(request.isPinned())) {
            return null;
        }
        return request.pinnedDays() == null ? null : LocalDateTime.now().plusDays(request.pinnedDays());
    }

    /** 由请求构建实体（source 由调用方决定：新增固定 ops，编辑沿用原值；管理端词归属全局 user_id=NULL） */
    private Suggestion buildSuggestion(SuggestionSaveRequest request, String content,
                                       LocalDateTime pinnedUntil, String source) {
        Suggestion suggestion = new Suggestion();
        suggestion.setContent(content);
        String capabilityRef = request.capabilityRef();
        suggestion.setCapabilityRef(capabilityRef == null || capabilityRef.isBlank() ? null : capabilityRef.trim());
        suggestion.setSource(source);
        suggestion.setIsPinned(Integer.valueOf(1).equals(request.isPinned()) ? 1 : 0);
        suggestion.setPinnedUntil(pinnedUntil);
        suggestion.setEnabled(Boolean.FALSE.equals(request.enabled()) ? 0 : 1);
        suggestion.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
        return suggestion;
    }

    /** Redis 集合读取（key 不存在/异常返回空集） */
    private Set<String> loadSet(String key) {
        try {
            return stringRedisTemplate.opsForSet().members(key);
        } catch (Exception e) {
            log.warn("suggestion redis set load failed, key={}, error={}", key, e.getMessage());
            return Set.of();
        }
    }

    private String seenKey(Integer userId) {
        return "ai_tdc:suggestion:seen:" + userId;
    }

    private String clickedKey(Integer userId) {
        return "ai_tdc:suggestion:clicked:" + userId;
    }
}
