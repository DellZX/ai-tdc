package com.aitdc.runtime.chat;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import com.aitdc.config.ToolExecutionProperties;
import com.aitdc.model.Skill;
import com.aitdc.service.SkillService;
import com.aitdc.service.chat.PageApiRelService;
import com.aitdc.service.chat.PageContextService;
import com.aitdc.service.reflection.AgentMemoryService;
import com.aitdc.service.userprofile.UserProfileService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * ChatSystemPromptService 技能注入冒烟测试。
 *
 * <p>覆盖 P0 验收标准: systemPrompt 只注入技能 L0 索引(名称+描述+标签),
 * 不注入技能正文内容; 索引段必须带 readSkill 按需加载指令。</p>
 *
 * @author ai-tdc
 * @date 2026-09-23
 */
class ChatSystemPromptServiceTest {

    /** 只在 SKILL.md 正文里存在的标记, 一旦出现在 systemPrompt 即视为正文泄漏 */
    private static final String BODY_SECRET = "正文秘密标记-跨表对比必须用统一口径事实表";

    private SkillService skillService;
    private ChatSystemPromptService promptService;

    @BeforeEach
    void setUp() {
        skillService = Mockito.mock(SkillService.class);
        promptService = new ChatSystemPromptService(
            skillService,
            Mockito.mock(UserProfileService.class),
            Mockito.mock(AgentMemoryService.class),
            Mockito.mock(PageContextService.class),
            Mockito.mock(PageApiRelService.class),
            // A2 改造：系统提示动态注入工具结果字符预算，测试用默认 50000 预算
            new ToolExecutionProperties());
    }

    /** 构造一个带正文的 global 技能 */
    private Skill globalSkillWithBody() {
        Skill skill = new Skill();
        skill.setId(1L);
        skill.setName("TDC数据查询图谱");
        skill.setIsGlobal(true);
        skill.setDescription("选表与口径铁律, 回答数据对比问题前必读");
        skill.setTags("选表,口径");
        skill.setContent("# 铁律\n" + BODY_SECRET);
        return skill;
    }

    @Test
    @DisplayName("验收1: systemPrompt 只含技能索引, 不含技能正文")
    void systemPromptContainsIndexNotBody() {
        when(skillService.listAvailableSkillIndex(7, 15)).thenReturn(List.of(globalSkillWithBody()));

        String prompt = promptService.buildSystemPrompt(7);

        // 索引要素: 名称/内置标记/标签/适用场景
        assertThat(prompt)
            .contains("TDC数据查询图谱")
            .contains("[内置]")
            .contains("选表,口径")
            .contains("选表与口径铁律");
        // 正文禁止注入
        assertThat(prompt).doesNotContain(BODY_SECRET);
    }

    @Test
    @DisplayName("验收2前置: 索引段带 readSkill 按需加载指令, 引导模型命中场景必读")
    void systemPromptCarriesReadSkillInstruction() {
        when(skillService.listAvailableSkillIndex(7, 15)).thenReturn(List.of(globalSkillWithBody()));

        String prompt = promptService.buildSystemPrompt(7);

        assertThat(prompt).contains("readSkill").contains("禁止凭名称与描述猜测技能内容");
    }

    @Test
    @DisplayName("无可用技能时不出现技能段")
    void systemPromptOmitsSkillSectionWhenEmpty() {
        when(skillService.listAvailableSkillIndex(7, 15)).thenReturn(List.of());

        String prompt = promptService.buildSystemPrompt(7);

        // 技能段不注入; readSkill 按需加载指令也不出现
        // (注意: 工具使用说明的能力工具清单合法提及 readSkill, 故断言技能段标记而非工具名)
        assertThat(prompt).doesNotContain("【可用技能】").doesNotContain("禁止凭名称与描述猜测技能内容");
    }

    @Test
    @DisplayName("普通会话注入能力边界声明: 研究工具(数据库直查/联网搜索)深度思考专属, 引导申请开通")
    void normalModeDeclaresCapabilityBoundary() {
        String prompt = promptService.buildSystemPrompt(7, ChatRuntimePreset.standard());

        // 话术对齐 master 权限收紧后的能力边界段：数据库直查/联网搜索收进深度思考专属，
        // 普通模式工具面收窄为直挂子集 + search_tools 检索
        assertThat(prompt)
            .contains("【当前会话能力边界")
            .contains("深度思考专属能力")
            .contains("申请开通深度思考权限");
    }

    @Test
    @DisplayName("深度思考模式注入表权限边界: searchTables 结果即权限集合, 引导申请表授权")
    void deepResearchDeclaresTablePermissionBoundary() {
        String prompt = promptService.buildSystemPrompt(7, ChatRuntimePreset.deepResearch());

        assertThat(prompt)
            .contains("权限边界铁律")
            .contains("表授权")
            .contains("申请表授权");
        // 深度思考不注入普通模式的"未开通"声明
        assertThat(prompt).doesNotContain("当前会话未开通");
    }
}
