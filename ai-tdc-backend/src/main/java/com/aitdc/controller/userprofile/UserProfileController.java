package com.aitdc.controller.userprofile;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.aitdc.dto.UserProfileFactParam;
import com.aitdc.model.UserProfileFact;
import com.aitdc.service.permission.CurrentUserService;
import com.aitdc.service.userprofile.UserProfileService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 用户画像管理接口：查看/新增/删除自己的画像事实，手动触发提炼。
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@RestController
@Validated
@RequestMapping("/ai-tdc/user-profile")
public class UserProfileController {

    private final UserProfileService userProfileService;
    private final CurrentUserService currentUserService;

    public UserProfileController(UserProfileService userProfileService,
                                 CurrentUserService currentUserService) {
        this.userProfileService = userProfileService;
        this.currentUserService = currentUserService;
    }

    /** 当前用户全部画像事实 */
    @GetMapping("/facts")
    public Map<String, Object> facts() {
        Integer userId = currentUserService.getCurrentUserId();
        if (userId == null) {
            return error(401, "请先登录");
        }
        List<UserProfileFact> facts = userProfileService.listFacts(userId);
        List<Map<String, Object>> data = facts.stream().map(fact -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", fact.getId());
            item.put("fact_type", fact.getFactType());
            item.put("fact_key", fact.getFactKey());
            item.put("fact_value", fact.getFactValue());
            item.put("source", fact.getSource());
            item.put("use_count", fact.getUseCount());
            item.put("updated_at", fact.getUpdatedAt());
            return item;
        }).toList();
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 0);
        response.put("data", data);
        return response;
    }

    /** 手动新增/更新一条画像事实 */
    @PostMapping("/facts")
    public Map<String, Object> addFact(@Valid @RequestBody UserProfileFactParam param) {
        Integer userId = currentUserService.getCurrentUserId();
        if (userId == null) {
            return error(401, "请先登录");
        }
        String message = userProfileService.rememberFact(
            userId, param.getFactKey(), param.getFactValue(), param.getFactType(), "manual");
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 0);
        response.put("message", message);
        return response;
    }

    /** 按 id 删除一条画像事实 */
    @DeleteMapping("/facts/{id}")
    public Map<String, Object> deleteFact(@Positive @PathVariable Long id) {
        Integer userId = currentUserService.getCurrentUserId();
        if (userId == null) {
            return error(401, "请先登录");
        }
        boolean removed = userProfileService.forgetFactById(userId, id);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", removed ? 0 : 404);
        response.put("message", removed ? "删除成功" : "记录不存在");
        return response;
    }

    /** 手动触发画像提炼（回看最近 3 天对话） */
    @PostMapping("/extract")
    public Map<String, Object> extract() {
        Integer userId = currentUserService.getCurrentUserId();
        if (userId == null) {
            return error(401, "请先登录");
        }
        String message = userProfileService.extractRecentForUser(userId);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 0);
        response.put("message", message);
        return response;
    }

    private Map<String, Object> error(int code, String message) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("code", code);
        resp.put("message", message);
        return resp;
    }
}
