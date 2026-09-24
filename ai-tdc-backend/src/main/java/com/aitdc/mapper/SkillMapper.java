package com.aitdc.mapper;

import java.util.List;
import java.util.Map;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.aitdc.config.datasource.AiTdcDataSource;
import com.aitdc.model.Skill;

@Mapper
@AiTdcDataSource
public interface SkillMapper {

    /**
     * 查询已发布技能列表。
     *
     * @param source 来源筛选：self=内部生成 / market=市场同步；null 或空=全部
     * @return 已发布技能列表
     */
    List<Skill> selectAllPublic(@Param("source") String source);

    /** 查询全部全局技能（is_global=TRUE，免安装即可用），按 use_count 降序 */
    List<Skill> selectAllGlobal();

    Skill selectById(@Param("id") Long id);

    /** 更新全局技能标记（is_global），供管理端把技能设为内置/取消内置 */
    int updateGlobalFlag(@Param("id") Long id, @Param("isGlobal") Boolean isGlobal);

    int incrementDownloads(@Param("id") Long id);

    int decrementDownloads(@Param("id") Long id);

    List<Skill> searchPublic(@Param("keyword") String keyword);

    int insertSkill(Skill s);

    int softDeleteSkill(@Param("id") Long id, @Param("ownerId") Integer ownerId);

    Skill selectByNameAndOwner(@Param("name") String name, @Param("ownerId") Integer uid);

    List<Map<String, Object>> selectLeaderboard();

    /**
     * 更新 Skill 的压缩包元信息(版本/大小/文件数/类型)。
     *
     * @param id Skill 主键
     * @param version 版本号
     * @param sizeBytes 解压后总大小
     * @param fileCount 文件数
     * @param skillType 类型(MARKDOWN_ONLY / WITH_SCRIPTS / WITH_ASSETS)
     * @return 更新条数
     */
    int updateSkillPackageInfo(@Param("id") Long id,
                                @Param("version") String version,
                                @Param("sizeBytes") Long sizeBytes,
                                @Param("fileCount") Integer fileCount,
                                @Param("skillType") String skillType);

    /**
     * 同名覆盖更新时刷新发布元信息与正文（frontmatter 可能变化的部分）。
     * 不动 status/owner_id/downloads/use_count，保留安装关系与统计数据。
     *
     * @param id          Skill 主键
     * @param description 新用途描述（SKILL.md frontmatter）
     * @param tags        新标签
     * @param isGlobal    是否全局技能（SKILL.md frontmatter global: true）
     * @param content     新 Markdown 正文（frontmatter 之后部分）
     * @param catalog     新目录（按正文标题重建的 JSON）
     * @param overview    新概述（frontmatter overview，缺省回落 description）
     * @param systemPrompt 新系统提示词（frontmatter system_prompt，可为 null）
     * @param example     新示例（frontmatter example，可为 null）
     * @return 更新条数
     */
    int updateSkillPublishMeta(@Param("id") Long id,
                                @Param("description") String description,
                                @Param("tags") String tags,
                                @Param("isGlobal") Boolean isGlobal,
                                @Param("content") String content,
                                @Param("catalog") String catalog,
                                @Param("overview") String overview,
                                @Param("systemPrompt") String systemPrompt,
                                @Param("example") String example);

    /** 按名称精确查询（含草稿/驳回，供自省生成草稿时查重，名称唯一约束） */
    Skill selectByName(@Param("name") String name);

    /** 查询全部待审核草稿（draft 状态，新在前） */
    List<Skill> selectDrafts();

    /**
     * 更新 Skill 状态（draft→published / draft→rejected）。
     *
     * @param id     Skill 主键
     * @param status 目标状态：published / rejected
     * @return 更新条数（仅 draft 状态可流转，非 draft 返回 0）
     */
    int updateStatus(@Param("id") Long id, @Param("status") String status);

    /** @技能 被调用时使用次数 +1（使用统计回流） */
    int incrementUseCount(@Param("id") Long id);

    /** 按上游来源地址查询（市场技能周度同步去重/更新用） */
    Skill selectBySourceUrl(@Param("sourceUrl") String sourceUrl);

    /**
     * 市场技能周度更新：内容/热度/状态整体刷新（重扫后的状态直接覆盖）。
     *
     * @param id             Skill 主键
     * @param description    描述
     * @param content        正文（SKILL.md）
     * @param example        示例
     * @param tags           标签
     * @param marketInstalls 市场热度（源仓库 star 数）
     * @param status         重扫后的状态（published/rejected）
     * @param reviewScore    LLM 复核结论（1=通过/0=可疑，无独立评分时为 null 保持不变）
     * @return 更新条数
     */
    int updateMarketSkill(@Param("id") Long id,
                          @Param("description") String description,
                          @Param("content") String content,
                          @Param("example") String example,
                          @Param("tags") String tags,
                          @Param("marketInstalls") Integer marketInstalls,
                          @Param("status") String status,
                          @Param("reviewScore") Integer reviewScore);
}
