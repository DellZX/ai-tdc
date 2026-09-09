package com.aitdc.mcp.tool;

import java.util.List;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.aitdc.context.AuthContextHolder;
import com.aitdc.model.UserProfileFact;
import com.aitdc.service.userprofile.UserProfileService;

/**
 * 用户实时记忆工具：让 AI 在对话中直接记住/忘记/查看用户事实。
 *
 * <p>典型触发：用户说"记住我主要看 QQ 音乐""以后叫我老王"时，
 * 模型调用 rememberUserFact 落库；画像会注入后续对话的 system prompt。</p>
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Component
public class UserProfileMemoryTools {

    private final UserProfileService userProfileService;

    public UserProfileMemoryTools(UserProfileService userProfileService) {
        this.userProfileService = userProfileService;
    }

    @Tool(description = "记住当前用户的一条偏好或事实，后续对话会自动参考。"
            + "当用户明确表达'记住''以后''我习惯'等长期偏好，或说出值得长期记住的信息时使用。"
            + "参数：fact_key（简短键名，2-6字，如 常用平台/称呼/输出偏好/关注艺人）、"
            + "fact_value（一句话事实，如 主要看QQ音乐的数据）、"
            + "fact_type（stable=长期偏好 / dynamic=近期关注，默认 stable）")
    public String rememberUserFact(
            @ToolParam(description = "简短键名，2-6字，如 常用平台/称呼/输出偏好") String factKey,
            @ToolParam(description = "一句话事实，如 主要看QQ音乐的数据") String factValue,
            @ToolParam(description = "stable=长期偏好 / dynamic=近期关注，默认 stable", required = false) String factType) {
        Integer userId = AuthContextHolder.getUserId();
        if (userId == null) {
            return "请先登录";
        }
        String type = UserProfileFact.TYPE_DYNAMIC.equals(factType)
                ? UserProfileFact.TYPE_DYNAMIC : UserProfileFact.TYPE_STABLE;
        return userProfileService.rememberFact(userId, factKey, factValue, type, "user_tool");
    }

    @Tool(description = "忘记当前用户的一条已记住的事实。当用户说'不用记了''删掉''改掉'某条偏好时使用。"
            + "参数：fact_key（要删除的事实键名）")
    public String forgetUserFact(
            @ToolParam(description = "要删除的事实键名") String factKey) {
        Integer userId = AuthContextHolder.getUserId();
        if (userId == null) {
            return "请先登录";
        }
        boolean removed = userProfileService.forgetFact(userId, factKey);
        return removed ? "已忘记：" + factKey : "没有找到这条记忆：" + factKey;
    }

    @Tool(description = "查看当前用户已记住的全部画像事实（长期偏好与近期关注）。"
            + "当用户问'你记得我什么''我的偏好有哪些'时使用。无需传参数。")
    public String listMyFacts() {
        Integer userId = AuthContextHolder.getUserId();
        if (userId == null) {
            return "请先登录";
        }
        List<UserProfileFact> facts = userProfileService.listFacts(userId);
        if (facts.isEmpty()) {
            return "当前还没有记住任何偏好";
        }
        StringBuilder result = new StringBuilder();
        for (UserProfileFact fact : facts) {
            result.append("[").append(fact.getFactType()).append("] ")
                .append(fact.getFactKey()).append("：").append(fact.getFactValue()).append("\n");
        }
        return result.toString();
    }
}
