package com.aitdc.rag;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * TableMetaStore 冒烟测试：embedding 文本拼接与 searchAsText 输出格式。
 *
 * <p>覆盖 P1 验收标准①：searchTables 命中同域多表时输出含「查询约束」（全表）
 * 与「同域提示」及全局技能引导。</p>
 *
 * @author ai-tdc
 * @date 2026-09-23
 */
class TableMetaStoreTest {

    private JdbcTemplate jdbcTemplate;
    private TableMetaStore store;

    @BeforeEach
    void setUp() {
        jdbcTemplate = Mockito.mock(JdbcTemplate.class);
        org.springframework.ai.embedding.EmbeddingModel embeddingModel =
            Mockito.mock(org.springframework.ai.embedding.EmbeddingModel.class);
        when(embeddingModel.embed(anyString())).thenReturn(new float[] {0.1f, 0.2f});
        // 部门/角色授权依赖用 mock 顶住（用例传 null userId，不会触达 mapper 查询）
        com.aitdc.service.permission.DeptGroupService deptGroupService =
            Mockito.mock(com.aitdc.service.permission.DeptGroupService.class);
        com.aitdc.mapper.BackendUserRoleMapper userRoleMapper =
            Mockito.mock(com.aitdc.mapper.BackendUserRoleMapper.class);
        store = new TableMetaStore(jdbcTemplate, embeddingModel, deptGroupService, userRoleMapper);
    }

    private Map<String, Object> topRow() {
        return Map.of(
            "database_name", "view_data",
            "table_name", "dmh_track_play_log_day_final",
            "table_comment", "DMH歌曲日播放日志去重终表",
            "business_domain", "播放数据",
            "keywords", "歌曲播放量,单曲播放",
            "is_big_table", Boolean.TRUE,
            "big_table_hint", "必须限定use_date范围后聚合，禁止全表扫描",
            "total_rows", 441188383L);
    }

    @Test
    @DisplayName("searchAsText 输出含查询约束(全表)、同域提示与全局技能引导, 且同域清单剔除候选表自身")
    void searchAsTextAppendsHintAndConstraint() {
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class)))
            .thenReturn(List.of(topRow()))
            .thenReturn(List.of(
                Map.of("database_name", "view_data", "table_name", "dmh_track_play_log_day_final",
                    "business_domain", "播放数据"),
                Map.of("database_name", "view_data", "table_name", "dmh_track_play_log_day",
                    "business_domain", "播放数据")));

        String output = store.searchAsText(new float[] {0.1f}, 5, null);

        // 查询约束: 小表 hint 也输出, 不再被 is_big_table 拦截
        assertThat(output).contains("查询约束：必须限定use_date范围后聚合，禁止全表扫描");
        // 同域提示: 候选表自身不重复罗列, 只列其他 1 张
        assertThat(output).contains("同域提示：播放数据域另有1张同类表（view_data.dmh_track_play_log_day）");
        assertThat(output).contains("跨表对比必须确认口径一致").contains("TDC数据查询图谱");
        // 末尾引导: 无法判断时先 readSkill
        assertThat(output).contains("readSkill").contains("禁止随机选一张");
    }

    @Test
    @DisplayName("命中行无同域其他表时不输出同域提示行")
    void searchAsTextOmitsHintWhenSingleTableInDomain() {
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class)))
            .thenReturn(List.of(topRow()))
            .thenReturn(List.of());

        String output = store.searchAsText(new float[] {0.1f}, 5, null);

        assertThat(output).doesNotContain("同域提示");
        assertThat(output).contains("查询约束：必须限定use_date范围后聚合");
    }

    @Test
    @DisplayName("buildEmbeddingText: 列名取前20个, 非法 JSON 降级用原始串")
    void buildEmbeddingTextFormats() {
        StringBuilder cols = new StringBuilder("[");
        for (int i = 1; i <= 25; i++) {
            if (i > 1) cols.append(",");
            cols.append("{\"name\":\"c").append(i).append("\",\"type\":\"String\"}");
        }
        cols.append("]");

        String text = store.buildEmbeddingText("view_data", "t1", "描述", "域", "kw", cols.toString());
        assertThat(text).startsWith("view_data.t1 描述 域 kw 列: c1")
            .contains("c20")
            .doesNotContain("c21");

        String fallback = store.buildEmbeddingText("view_data", "t1", "描述", "域", "kw", "not-json");
        assertThat(fallback).endsWith("列: not-json");
    }
}
