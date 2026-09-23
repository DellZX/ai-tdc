package com.aitdc.mcp.tool;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.jdbc.core.JdbcTemplate;

import com.aitdc.context.AuthContextHolder;
import com.aitdc.mapper.SkillFileMapper;
import com.aitdc.mapper.SkillInstallMapper;
import com.aitdc.mapper.SkillMapper;
import com.aitdc.model.Skill;
import com.aitdc.model.SkillFile;
import com.aitdc.service.SkillService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * SkillTools 渐进式披露工具冒烟测试。
 *
 * <p>覆盖 P0 验收标准: readSkillFile 合法路径可取到 references 内容、
 * 非法路径被拒、文件不存在时带回真实清单、未安装用户读非 global 技能被拒。</p>
 *
 * @author ai-tdc
 * @date 2026-09-23
 */
class SkillToolsTest {

    private static final int USER_ID = 42;
    private static final String GLOBAL_SKILL = "TDC数据查询图谱";

    private SkillMapper skillMapper;
    private SkillInstallMapper skillInstallMapper;
    private SkillFileMapper skillFileMapper;
    private SkillService skillService;
    private SkillTools skillTools;

    @BeforeEach
    void setUp() {
        AuthContextHolder.setUserId(USER_ID);
        skillMapper = Mockito.mock(SkillMapper.class);
        skillInstallMapper = Mockito.mock(SkillInstallMapper.class);
        skillFileMapper = Mockito.mock(SkillFileMapper.class);
        skillService = new SkillService(skillMapper, skillInstallMapper, skillFileMapper,
            Mockito.mock(JdbcTemplate.class));
        skillTools = new SkillTools(skillService);
    }

    @AfterEach
    void tearDown() {
        AuthContextHolder.clear();
    }

    /** 注册一个 global 技能: 含 SKILL.md 入口 + references/play-log-tables.md 附件 */
    private void mockGlobalSkillWithFiles() {
        Skill global = new Skill();
        global.setId(1L);
        global.setName(GLOBAL_SKILL);
        global.setIsGlobal(true);
        global.setDescription("选表/口径铁律");

        SkillFile entry = new SkillFile();
        entry.setIsEntry(1);
        entry.setRelativePath("SKILL.md");
        entry.setContentText("# 选表铁律\n播放量表按用途分三张, 禁止混用。");

        SkillFile reference = new SkillFile();
        reference.setIsEntry(0);
        reference.setRelativePath("references/play-log-tables.md");
        reference.setContentText("【铁律】播放量跨表对比必须用统一口径的事实表。");

        when(skillMapper.selectAllGlobal()).thenReturn(List.of(global));
        when(skillFileMapper.selectBySkillId(1L)).thenReturn(List.of(entry, reference));
        // readSkillFile 第一优先: skill_id + 相对路径精确匹配
        when(skillFileMapper.selectBySkillIdAndPath(1L, "references/play-log-tables.md")).thenReturn(reference);
    }

    @Test
    @DisplayName("验收3: readSkillFile 合法路径可取到 references 附件内容")
    void readSkillFileReturnsReferenceContent() {
        mockGlobalSkillWithFiles();

        String content = skillTools.readSkillFile(GLOBAL_SKILL, "references/play-log-tables.md");

        assertThat(content).contains("播放量跨表对比必须用统一口径");
    }

    @Test
    @DisplayName("验收3: readSkillFile 非法路径(穿越/绝对/SKILL.md/危险扩展名)一律被拒")
    void readSkillFileRejectsIllegalPaths() {
        mockGlobalSkillWithFiles();

        // 路径穿越
        assertThat(skillTools.readSkillFile(GLOBAL_SKILL, "../../etc/passwd")).contains("非法文件路径");
        // 绝对路径
        assertThat(skillTools.readSkillFile(GLOBAL_SKILL, "/etc/passwd")).contains("非法文件路径");
        // 入口文件不在白名单前缀内(应由 readSkill 读)
        assertThat(skillTools.readSkillFile(GLOBAL_SKILL, "SKILL.md")).contains("非法文件路径");
        // 危险扩展名
        assertThat(skillTools.readSkillFile(GLOBAL_SKILL, "references/hack.exe")).contains("非法文件路径");

        // 被拒时不得触达 Service 读取层
        verify(skillFileMapper, never()).selectBySkillIdAndPath(anyLong(), anyString());
    }

    @Test
    @DisplayName("readSkillFile 支持 ZIP 根目录前缀后缀兜底匹配")
    void readSkillFileFallsBackToSuffix() {
        Skill global = new Skill();
        global.setId(2L);
        global.setName(GLOBAL_SKILL);
        global.setIsGlobal(true);
        when(skillMapper.selectAllGlobal()).thenReturn(List.of(global));

        SkillFile withPrefix = new SkillFile();
        withPrefix.setRelativePath("TDC数据查询图谱/references/play-log-tables.md");
        withPrefix.setContentText("ZIP 根目录前缀兜底内容");
        when(skillFileMapper.selectBySkillId(2L)).thenReturn(List.of(withPrefix));

        String content = skillTools.readSkillFile(GLOBAL_SKILL, "references/play-log-tables.md");

        assertThat(content).contains("ZIP 根目录前缀兜底内容");
    }

    @Test
    @DisplayName("readSkillFile 文件不存在时带回真实可用清单")
    void readSkillFileReturnsAvailableListWhenMissing() {
        mockGlobalSkillWithFiles();

        String result = skillTools.readSkillFile(GLOBAL_SKILL, "references/not-exist.md");

        assertThat(result).contains("没有文件").contains("references/play-log-tables.md");
    }

    @Test
    @DisplayName("readSkill 返回 SKILL.md 正文并附渐进式读取指引")
    void readSkillReturnsBodyWithGuidance() {
        mockGlobalSkillWithFiles();

        String body = skillTools.readSkill(GLOBAL_SKILL);

        assertThat(body).contains("选表铁律").contains("listSkillFiles");
    }

    @Test
    @DisplayName("验收4: 未安装用户读取非 global 技能被拒")
    void readNonGlobalSkillWithoutInstallRejected() {
        when(skillMapper.selectAllGlobal()).thenReturn(List.of());
        when(skillInstallMapper.selectInstalledByUserId(USER_ID)).thenReturn(List.of());

        String result = skillTools.readSkill("别人的私有技能");

        assertThat(result).contains("未找到可读技能");
    }

    @Test
    @DisplayName("验收4: 未安装用户读取 global 技能成功(免安装)")
    void readGlobalSkillWithoutInstallSucceeds() {
        mockGlobalSkillWithFiles();

        String body = skillTools.readSkill(GLOBAL_SKILL);

        assertThat(body).contains("选表铁律");
    }
}
