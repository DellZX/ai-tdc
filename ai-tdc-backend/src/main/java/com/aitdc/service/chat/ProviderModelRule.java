package com.aitdc.service.chat;

import java.util.regex.Pattern;

/**
 * 单个厂商的模型识别规则（供 {@link ModelCatalogService} 筛选使用）。
 *
 * <p>一条规则描述：如何从百炼 /models 返回的模型 ID 中识别出本厂商的对话模型、
 * 如何剥品牌前缀生成展示名、名单内最多保留几个、哪些模型可豁免全局黑名单。</p>
 *
 * @author ai-tdc
 * @date 2026-10-20
 */
public class ProviderModelRule {

    /** 厂商展示名（同时决定下拉分组顺序与前端默认厂商匹配） */
    private final String provider;

    /** 模型 ID 识别正则：必须带一个捕获组解析版本号（如 4.1 -> 4.1），允许可选渠道前缀 */
    private final Pattern prefixPattern;

    /** 展示名剥前缀正则：从模型 ID 头部剥掉厂家品牌串（含渠道前缀），剩余部分拼进 label */
    private final Pattern stripPattern;

    /** 展示名前缀（如 DeepSeek / Qwen），与剥前缀后的剩余部分拼成最终 label */
    private final String labelPrefix;

    /** 本厂商在下拉中最多保留的模型个数 */
    private final int keep;

    /** 黑名单豁免正则：命中则跳过全局黑名单（用于放开日期快照 / code / preview 等变体），null 表示不豁免 */
    private final Pattern allowPattern;

    public ProviderModelRule(String provider, Pattern prefixPattern, Pattern stripPattern,
                             String labelPrefix, int keep, Pattern allowPattern) {
        this.provider = provider;
        this.prefixPattern = prefixPattern;
        this.stripPattern = stripPattern;
        this.labelPrefix = labelPrefix;
        this.keep = keep;
        this.allowPattern = allowPattern;
    }

    public String getProvider() {
        return provider;
    }

    public Pattern getPrefixPattern() {
        return prefixPattern;
    }

    public Pattern getStripPattern() {
        return stripPattern;
    }

    public String getLabelPrefix() {
        return labelPrefix;
    }

    public int getKeep() {
        return keep;
    }

    public Pattern getAllowPattern() {
        return allowPattern;
    }
}
