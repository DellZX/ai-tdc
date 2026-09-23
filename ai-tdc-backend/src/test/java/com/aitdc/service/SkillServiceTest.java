package com.aitdc.service;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.jdbc.core.JdbcTemplate;

import com.aitdc.mapper.SkillFileMapper;
import com.aitdc.mapper.SkillInstallMapper;
import com.aitdc.mapper.SkillMapper;
import com.aitdc.model.Skill;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * SkillService 全局技能索引冒烟测试。
 *
 * <p>覆盖: global + 已安装合并去重(global 优先)、global 置顶排序、
 * 索引条数截断, 以及 updateGlobalFlag 委托。</p>
 *
 * @author ai-tdc
 * @date 2026-09-23
 */
class SkillServiceTest {

    private static final int USER_ID = 42;

    private SkillMapper skillMapper;
    private SkillInstallMapper skillInstallMapper;
    private SkillService skillService;

    @BeforeEach
    void setUp() {
        skillMapper = Mockito.mock(SkillMapper.class);
        skillInstallMapper = Mockito.mock(SkillInstallMapper.class);
        SkillFileMapper skillFileMapper = Mockito.mock(SkillFileMapper.class);
        skillService = new SkillService(skillMapper, skillInstallMapper, skillFileMapper,
            Mockito.mock(JdbcTemplate.class));
    }

    private Skill skill(Long id, String name, boolean global, int useCount) {
        Skill s = new Skill();
        s.setId(id);
        s.setName(name);
        s.setIsGlobal(global);
        s.setUseCount(useCount);
        return s;
    }

    @Test
    @DisplayName("索引 = global + 已安装, 按 id 合并去重, global 条目置顶")
    void availableSkillIndexMergesAndPinsGlobal() {
        Skill globalHigh = skill(1L, "查询图谱", true, 1);
        Skill globalLow = skill(2L, "旧铁律", true, 99);
        Skill installedPrivate = skill(3L, "私有技能", false, 50);
        when(skillMapper.selectAllGlobal()).thenReturn(List.of(globalHigh, globalLow));
        // 用户同时安装了一个 global 技能(1L) -> 必须去重且保留 global 版本
        when(skillInstallMapper.selectInstalledByUserId(USER_ID)).thenReturn(List.of(globalHigh, installedPrivate));

        List<Skill> index = skillService.listAvailableSkillIndex(USER_ID, 15);

        assertThat(index).hasSize(3);
        // global 一律置顶(不因 use_count 低而沉底); global 内部按 use_count 降序: 99 在 1 前
        assertThat(index.get(0).getId()).isEqualTo(2L);
        assertThat(index.get(1).getId()).isEqualTo(1L);
        assertThat(index.get(2).getId()).isEqualTo(3L);
    }

    @Test
    @DisplayName("索引条数按 maxCount 截断, 防止安装过多撑爆 prompt")
    void availableSkillIndexTruncates() {
        Skill g1 = skill(1L, "图谱1", true, 0);
        Skill g2 = skill(2L, "图谱2", true, 0);
        Skill private1 = skill(3L, "私有1", false, 0);
        when(skillMapper.selectAllGlobal()).thenReturn(List.of(g1, g2));
        when(skillInstallMapper.selectInstalledByUserId(USER_ID)).thenReturn(List.of(private1));

        List<Skill> index = skillService.listAvailableSkillIndex(USER_ID, 2);

        assertThat(index).hasSize(2);
        assertThat(index).containsExactly(g1, g2);
    }

    @Test
    @DisplayName("匿名用户(null)只看到 global 技能, 不查安装表")
    void availableSkillIndexForAnonymous() {
        Skill g1 = skill(1L, "图谱", true, 0);
        when(skillMapper.selectAllGlobal()).thenReturn(List.of(g1));

        List<Skill> index = skillService.listAvailableSkillIndex(null, 15);

        assertThat(index).containsExactly(g1);
        // 匿名不得触达安装表查询
        Mockito.verifyNoInteractions(skillInstallMapper);
    }

    @Test
    @DisplayName("resolveReadableSkillByName 支持 @ 前缀与大小写不敏感")
    void resolveReadableSkillNormalizesName() {
        when(skillMapper.selectAllGlobal()).thenReturn(List.of(skill(1L, "TDC数据查询图谱", true, 0)));

        Skill resolved = skillService.resolveReadableSkillByName(USER_ID, "@tdc数据查询图谱");

        assertThat(resolved).isNotNull();
        assertThat(resolved.getId()).isEqualTo(1L);
    }

    @Test
    @DisplayName("updateGlobalFlag 委托 Mapper 并返回是否更新成功")
    void updateGlobalFlagDelegatesToMapper() {
        when(skillMapper.updateGlobalFlag(1L, true)).thenReturn(1);
        when(skillMapper.updateGlobalFlag(2L, true)).thenReturn(0);

        assertThat(skillService.updateGlobalFlag(1L, true)).isTrue();
        assertThat(skillService.updateGlobalFlag(2L, true)).isFalse();
    }
}
