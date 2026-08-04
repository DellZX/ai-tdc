package com.aitdc.mapper;

import java.util.List;
import java.util.Map;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.aitdc.config.datasource.AiTdcDataSource;
import com.aitdc.model.Skill;
import com.aitdc.model.SkillInstall;

@Mapper
@AiTdcDataSource
public interface SkillMapper {

    List<Skill> selectAllPublic();

    Skill selectById(@Param("id") Long id);

    int incrementDownloads(@Param("id") Long id);

    int decrementDownloads(@Param("id") Long id);

    List<Skill> selectInstalledByUserId(@Param("userId") Integer userId);

    int insertInstall(SkillInstall record);

    int uninstall(@Param("skillId") Long skillId, @Param("userId") Integer userId);

    SkillInstall selectInstallBySkillIdAndUserId(@Param("skillId") Long skillId,
                                                  @Param("userId") Integer userId);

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
}
