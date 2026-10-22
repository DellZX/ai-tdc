package com.aitdc.service.chat;

import java.util.List;

import com.aitdc.vo.ChatModelVo;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;

/**
 * resolveFallbackModel 评分规则单测（不起服务：真实构造 + spy 固定模型列表）。
 *
 * <p>覆盖规则：排除主模型自身 → 异厂商优先 → qwen 系优先 → 列表顺序 →
 * 无候选返回 null（调用方走写死 qwen3.8-flash 兜底）。</p>
 *
 * @author ai-tdc
 * @date 2026-10-22
 */
class ModelCatalogServiceResolveFallbackTest {

    private ModelCatalogService service;

    @BeforeEach
    void setUp() {
        service = spy(new ModelCatalogService());
    }

    /** 模拟百炼筛选后的列表结构：DeepSeek 在前、qwen 居中、GLM/Kimi 在后 */
    private List<ChatModelVo> fullList() {
        return List.of(
            ChatModelVo.of("deepseek-v4.1-flash", "DeepSeek-V4.1-Flash", "DeepSeek"),
            ChatModelVo.of("deepseek-v4.1-flash-1017", "DeepSeek-V4.1-Flash-1017", "DeepSeek"),
            ChatModelVo.of("qwen3.8-max", "通义千问3.8-Max", "通义千问"),
            ChatModelVo.of("qwen3.8-flash", "通义千问3.8-Flash", "通义千问"),
            ChatModelVo.of("ZHIPU/GLM-5.3-FlashX", "GLM-5.3-FlashX", "GLM"),
            ChatModelVo.of("kimi-k3", "Kimi-K3", "Kimi"));
    }

    private void stubModels(List<ChatModelVo> models) {
        doReturn(models).when(service).listModels();
    }

    @Test
    @DisplayName("现状场景：主模型 deepseek flash → 选异厂商 qwen3.8-flash（与现行为一致）")
    void shouldPickQwenFlashForDeepSeekPrimary() {
        stubModels(fullList());
        assertThat(service.resolveFallbackModel("deepseek-v4.1-flash")).isEqualTo("qwen3.8-flash");
    }

    @Test
    @DisplayName("qwen flash 下线：自动漂移到异厂商 GLM flash，无需改代码")
    void shouldDriftToGlmFlashWhenQwenFlashOffline() {
        stubModels(List.of(
            ChatModelVo.of("deepseek-v4.1-flash", "DeepSeek-V4.1-Flash", "DeepSeek"),
            ChatModelVo.of("deepseek-v4.1-flash-1017", "DeepSeek-V4.1-Flash-1017", "DeepSeek"),
            ChatModelVo.of("qwen3.8-max", "通义千问3.8-Max", "通义千问"),
            ChatModelVo.of("ZHIPU/GLM-5.3-FlashX", "GLM-5.3-FlashX", "GLM"),
            ChatModelVo.of("kimi-k3", "Kimi-K3", "Kimi")));
        assertThat(service.resolveFallbackModel("deepseek-v4.1-flash"))
            .isEqualTo("ZHIPU/GLM-5.3-FlashX");
    }

    @Test
    @DisplayName("主模型为 qwen max：排除同厂商 qwen flash → 异厂商平分时按列表顺序选 deepseek flash")
    void shouldAvoidSameProviderWhenPrimaryIsQwen() {
        stubModels(fullList());
        // deepseek-v4.1-flash 与 GLM-5.3-FlashX 同为异厂商非 qwen（1 分），
        // 平分按列表顺序取前者（DeepSeek 在前，且为长期实测的默认主模型）
        assertThat(service.resolveFallbackModel("qwen3.8-max")).isEqualTo("deepseek-v4.1-flash");
    }

    @Test
    @DisplayName("仅剩同厂商 flash：接受同厂商日期快照兜底（总比无备用强）")
    void shouldAcceptSameProviderFlashAsLastResort() {
        stubModels(List.of(
            ChatModelVo.of("deepseek-v4.1-flash", "DeepSeek-V4.1-Flash", "DeepSeek"),
            ChatModelVo.of("deepseek-v4.1-flash-1017", "DeepSeek-V4.1-Flash-1017", "DeepSeek"),
            ChatModelVo.of("kimi-k3", "Kimi-K3", "Kimi")));
        assertThat(service.resolveFallbackModel("deepseek-v4.1-flash"))
            .isEqualTo("deepseek-v4.1-flash-1017");
    }

    @Test
    @DisplayName("列表无任何 flash 候选：返回 null，由调用方走写死兜底")
    void shouldReturnNullWhenNoFlashCandidate() {
        stubModels(List.of(
            ChatModelVo.of("deepseek-v4.1", "DeepSeek-V4.1", "DeepSeek"),
            ChatModelVo.of("kimi-k3", "Kimi-K3", "Kimi")));
        assertThat(service.resolveFallbackModel("deepseek-v4.1")).isNull();
    }

    @Test
    @DisplayName("主模型不在列表（自选模型已下线）：厂商未知按 qwen 系优先")
    void shouldPickQwenFlashWhenPrimaryNotInList() {
        stubModels(fullList());
        assertThat(service.resolveFallbackModel("deepseek-v3.0-gone")).isEqualTo("qwen3.8-flash");
    }

    @Test
    @DisplayName("排除自身：主模型本身是 flash 时绝不选自己重试")
    void shouldExcludePrimaryModelItself() {
        stubModels(List.of(
            ChatModelVo.of("qwen3.8-flash", "通义千问3.8-Flash", "通义千问"),
            ChatModelVo.of("ZHIPU/GLM-5.3-FlashX", "GLM-5.3-FlashX", "GLM")));
        // 主模型 qwen3.8-flash：同名排除 + 同厂商降权 → GLM
        assertThat(service.resolveFallbackModel("qwen3.8-flash")).isEqualTo("ZHIPU/GLM-5.3-FlashX");
    }
}
