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
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import com.aitdc.dto.SuggestionSaveRequest;
import com.aitdc.mapper.SuggestionMapper;
import com.aitdc.model.Suggestion;
import com.aitdc.vo.SuggestionItem;

/**
 * 建议词服务：统一池查询（运营位+定时 AI 词）、曝光/点击去重、管理端 CRUD。
 *
 * <p>词全部来自 ai_td_suggestion 表（source 区分 ops=管理端指定 / ai=定时生成），
 * 查询纯查表毫秒级返回；曝光与点击分别记入 Redis 集合
 * （seen TTL 7 天、clicked TTL 30 天），已点击的词不再返回，
 * 曝光过的词尽量不再返回（池子耗尽时放开只排已点击）。</p>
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

    private final SuggestionMapper suggestionMapper;
    private final SuggestionAiGenerator suggestionAiGenerator;
    private final StringRedisTemplate stringRedisTemplate;

    public SuggestionService(SuggestionMapper suggestionMapper,
                             SuggestionAiGenerator suggestionAiGenerator,
                             StringRedisTemplate stringRedisTemplate) {
        this.suggestionMapper = suggestionMapper;
        this.suggestionAiGenerator = suggestionAiGenerator;
        this.stringRedisTemplate = stringRedisTemplate;
    }

    // ==================== 首页查询 ====================

    /**
     * 首页建议词：纯查表（置顶 + 轮换池）。
     * 置顶词（is_pinned=1 且未到期）始终返回，不受曝光/点击过滤；
     * 其余词（非置顶运营位 + AI）进轮换池：优先未曝光未点击，池子耗尽时
     * 放开曝光限制（仍排已点击）随机补足，保证换一批总有变化。
     */
    public List<SuggestionItem> listSuggestions(Integer userId, boolean refresh) {
        Set<String> clicked = loadSet(clickedKey(userId));
        Set<String> seen = loadSet(seenKey(userId));
        List<Suggestion> enabled = suggestionMapper.selectEnabled();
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
     * 批量生成一批 AI 建议词并入库（source=ai）。
     * 调用方：SuggestionDailyJob（每晚定时）与管理端"立即生成"接口。
     * 流程：①组装已有词集合 ②LLM 生成（内部校验去重）③逐条入库（单条失败不中断）。
     *
     * @return 成功插入的条目
     */
    public List<SuggestionItem> generateBatchNow() {
        Set<String> existing = new HashSet<>();
        for (Suggestion row : suggestionMapper.selectAll()) {
            if (row.getContent() != null) {
                existing.add(row.getContent());
            }
        }
        List<SuggestionItem> items = suggestionAiGenerator.generateBatch(existing);
        if (items.isEmpty()) {
            return List.of();
        }
        List<SuggestionItem> inserted = new ArrayList<>();
        for (SuggestionItem item : items) {
            try {
                Suggestion row = new Suggestion();
                row.setContent(item.content());
                row.setCapabilityRef(item.toolName());
                row.setSource(SOURCE_AI);
                row.setIsPinned(0);
                row.setEnabled(1);
                row.setSortOrder(0);
                suggestionMapper.insert(row);
                inserted.add(item);
            } catch (Exception e) {
                log.warn("suggestion batch insert failed, content={}, error={}",
                    item.content(), e.getMessage());
            }
        }
        return inserted;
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

    /** 管理列表：全部未删除项（含停用，区分来源） */
    public List<Suggestion> listAll() {
        return suggestionMapper.selectAll();
    }

    /**
     * 新增/编辑共用：content 唯一性校验 + 置顶换算后落库。
     * 来源约束：新增一律 ops（管理端指定）；编辑保留原 source，管理端不可改写来源。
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

    /** 逻辑删除 */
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

    /** 由请求构建实体（source 由调用方决定：新增固定 ops，编辑沿用原值） */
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
