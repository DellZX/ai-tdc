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

    List<Skill> selectAllPublic();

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
}
