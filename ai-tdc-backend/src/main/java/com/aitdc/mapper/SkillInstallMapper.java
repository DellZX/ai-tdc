package com.aitdc.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.aitdc.config.datasource.AiTdcDataSource;
import com.aitdc.model.Skill;
import com.aitdc.model.SkillInstall;

/**
 * Skill 安装记录 Mapper,对应 ai_td_skill_install 表。
 *
 * <p>单表 CRUD:插入/卸载/查重/按用户查询。</p>
 * <p>selectInstalledByUserId 为 JOIN 查询(返回 Skill 列表),
 * 主过滤条件在 ai_td_skill_install 表,按 L0 第 26 条归属本 Mapper。</p>
 *
 * @author ai-tdc
 * @date 2026-08-17
 */
@Mapper
@AiTdcDataSource
public interface SkillInstallMapper {

    /**
     * 插入安装记录。
     *
     * @param record 安装记录
     * @return 插入条数
     */
    int insertInstall(SkillInstall record);

    /**
     * 卸载:按 skill_id + user_id 删除安装记录。
     *
     * @param skillId Skill 主键
     * @param userId  用户 id
     * @return 删除条数
     */
    int uninstall(@Param("skillId") Long skillId, @Param("userId") Integer userId);

    /**
     * 按 skill_id + user_id 查询安装记录(防重复安装)。
     *
     * @param skillId Skill 主键
     * @param userId  用户 id
     * @return 安装记录,无则 null
     */
    SkillInstall selectInstallBySkillIdAndUserId(@Param("skillId") Long skillId,
                                                  @Param("userId") Integer userId);

    /**
     * 查询用户已安装的 Skill 列表(JOIN ai_td_skill)。
     *
     * @param userId 用户 id
     * @return Skill 列表(按 installed_at 倒序)
     */
    List<Skill> selectInstalledByUserId(@Param("userId") Integer userId);
}
