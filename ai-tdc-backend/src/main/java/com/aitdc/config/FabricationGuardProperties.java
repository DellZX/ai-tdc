package com.aitdc.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 编造防线（fabrication guard）配置。
 *
 * <p>背景：模型（deepseek-v4.1-flash 等）偶发不发起真实工具调用，而是在正文/思考文本里
 * 叙述"假设返回为……"并给出凭空编造的数值（事故 case：session fb034695）。
 * 本配置控制 {@link com.aitdc.service.chat.ChatFabricationGuard} 的检测与纠偏行为。</p>
 *
 * <p>对应 application.yml 配置前缀：{@code ai.tdc.fabrication-guard}</p>
 *
 * @author ai-tdc
 * @date 2026-10-17
 */
@Component
@ConfigurationProperties(prefix = "ai.tdc.fabrication-guard")
public class FabricationGuardProperties {

    /** 编造防线总开关。默认开启；关闭后流中拦截与收尾校验全部跳过（仅用于紧急止损）。 */
    private boolean enabled = true;

    /** 纠偏重试的最大次数。检测到伪调用后断流重跑的额度上限，默认 1 次（避免无限循环烧 token）。 */
    private int maxCorrectionRetries = 1;

    /** 纠偏重试轮是否强制 tool_choice=required（逼模型必须发起真实工具调用）。 */
    private boolean enforceToolChoice = true;

    /** 收尾时是否执行 grounding 数字溯源校验（非阻断，只落 grounding_check 事件做指标观测）。 */
    private boolean groundingCheckEnabled = true;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getMaxCorrectionRetries() {
        return maxCorrectionRetries;
    }

    public void setMaxCorrectionRetries(int maxCorrectionRetries) {
        this.maxCorrectionRetries = maxCorrectionRetries;
    }

    public boolean isEnforceToolChoice() {
        return enforceToolChoice;
    }

    public void setEnforceToolChoice(boolean enforceToolChoice) {
        this.enforceToolChoice = enforceToolChoice;
    }

    public boolean isGroundingCheckEnabled() {
        return groundingCheckEnabled;
    }

    public void setGroundingCheckEnabled(boolean groundingCheckEnabled) {
        this.groundingCheckEnabled = groundingCheckEnabled;
    }
}
