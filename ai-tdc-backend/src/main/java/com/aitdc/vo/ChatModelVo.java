package com.aitdc.vo;

/**
 * 可选模型 VO（供前端模型下拉展示）。
 *
 * <p>响应字段全部使用 snake_case，由 Jackson 全局 snake_case 序列化配置处理
 * （modelId → model_id）。
 *
 * @author ai-tdc
 * @date 2026-09-10
 */
public class ChatModelVo {

    /** 模型 ID（厂商官方模型名，如 deepseek-v4-flash / MiniMax-M3，请求透传用） */
    private String modelId;

    /** 展示名（厂商前缀美化后的模型名） */
    private String label;

    /** 所属厂商：DeepSeek / MiniMax */
    private String provider;

    /** 是否支持图片理解（vision）：true 时前端下拉展示「图片」标签，后续图片附件按此路由 */
    private boolean vision;

    public ChatModelVo() {
    }

    public ChatModelVo(String modelId, String label, String provider) {
        this(modelId, label, provider, false);
    }

    public ChatModelVo(String modelId, String label, String provider, boolean vision) {
        this.modelId = modelId;
        this.label = label;
        this.provider = provider;
        this.vision = vision;
    }

    /** 快速构造 VO（默认不支持图片理解） */
    public static ChatModelVo of(String modelId, String label, String provider) {
        return new ChatModelVo(modelId, label, provider, false);
    }

    /** 快速构造 VO（指定是否支持图片理解） */
    public static ChatModelVo of(String modelId, String label, String provider, boolean vision) {
        return new ChatModelVo(modelId, label, provider, vision);
    }

    public String getModelId() {
        return modelId;
    }

    public void setModelId(String modelId) {
        this.modelId = modelId;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public boolean isVision() {
        return vision;
    }

    public void setVision(boolean vision) {
        this.vision = vision;
    }
}
