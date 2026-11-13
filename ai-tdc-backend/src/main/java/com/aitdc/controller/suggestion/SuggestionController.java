package com.aitdc.controller.suggestion;

import java.util.List;
import java.util.Map;

import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.dto.SuggestionFeedbackRequest;
import com.aitdc.dto.SuggestionSaveRequest;
import com.aitdc.model.Suggestion;
import com.aitdc.service.permission.CurrentUserService;
import com.aitdc.service.suggestion.SuggestionService;
import com.aitdc.vo.SuggestionItem;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;

/**
 * 对话首页建议词接口。
 *
 * <p>路径前缀 /ai-tdc/suggestions（/ai-tdc/ 前缀登录即放行，细粒度权限在本层做）：</p>
 * <ul>
 *   <li>GET /suggestions?refresh=false：首页建议词（运营位+个性化，登录用户）</li>
 *   <li>POST /suggestions/feedback：曝光/点击上报（fire-and-forget）</li>
 *   <li>GET /suggestions/admin/list：管理列表（fab-manage 权限或 admin）</li>
 *   <li>POST /suggestions/admin/save：新增/编辑（fab-manage 权限或 admin）</li>
 *   <li>POST /suggestions/admin/{id}/delete：逻辑删除（fab-manage 权限或 admin）</li>
 * </ul>
 *
 * @author ai-tdc
 * @date 2026-10-27
 */
@RestController
@RequestMapping("/ai-tdc/suggestions")
@Validated
public class SuggestionController {

    private final SuggestionService suggestionService;
    private final CurrentUserService currentUserService;

    public SuggestionController(SuggestionService suggestionService,
                                CurrentUserService currentUserService) {
        this.suggestionService = suggestionService;
        this.currentUserService = currentUserService;
    }

    /** 首页建议词：refresh=true 为"换一批"强制刷新个性化词（5 分钟保护窗内回缓存） */
    @GetMapping
    public List<SuggestionItem> list(
            @RequestParam(name = "refresh", defaultValue = "false") boolean refresh) {
        return suggestionService.listSuggestions(currentUserService.getCurrentUserId(), refresh);
    }

    /** 曝光/点击上报：前端 fire-and-forget，不等待结果 */
    @PostMapping("/feedback")
    public Map<String, Object> feedback(@RequestBody SuggestionFeedbackRequest request) {
        suggestionService.recordFeedback(currentUserService.getCurrentUserId(),
            request.shownContents(), request.clickedContent());
        return Map.of("recorded", true);
    }

    /** 管理列表：仅 fab-manage 权限或 admin（含停用项） */
    @GetMapping("/admin/list")
    public List<Suggestion> listAll() {
        requireManagePermission();
        return suggestionService.listAll();
    }

    /** 新增/编辑：仅 fab-manage 权限或 admin */
    @PostMapping("/admin/save")
    public Suggestion save(@Valid @RequestBody SuggestionSaveRequest request) {
        requireManagePermission();
        return suggestionService.save(request);
    }

    /** 逻辑删除：仅 fab-manage 权限或 admin */
    @PostMapping("/admin/{id}/delete")
    public Map<String, Object> delete(@Positive @PathVariable("id") Long id) {
        requireManagePermission();
        suggestionService.delete(id);
        return Map.of("deleted", true);
    }

    /** 立即为近 7 天活跃用户逐人生成专属建议词（与每晚定时任务同链路）：仅 fab-manage 权限或 admin */
    @PostMapping("/admin/generate")
    public Map<String, Object> generateNow() {
        requireManagePermission();
        int inserted = suggestionService.generateForActiveUsers();
        return Map.of("inserted", inserted);
    }

    /** 管理权限判定：与悬浮球管理同款（权限码或 admin 角色任一命中即放行） */
    private void requireManagePermission() {
        if (!currentUserService.hasPermission(CurrentUserService.FAB_MANAGE_PERMISSION)
                && !currentUserService.isAdmin()) {
            throw new IllegalStateException("无建议词管理权限（需要 ai-tdc:fab-manage 或 admin 角色）");
        }
    }
}
