package com.aitdc.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.aitdc.config.datasource.AiTdcDataSource;
import com.aitdc.model.Skill;
import com.aitdc.model.SkillInstall;

/**
 * Skill 技能市场 Mapper。
 *
 * <p>提供 Skill 元数据查询、下载量自增、用户安装记录管理。</p>
 *
 * @author ai-tdc
 * @date 2026-07-15
 */
@Mapper
@AiTdcDataSource
public interface SkillMapper {

    /**
     * 查询所有公开且未删除的 Skill，按下载量降序排列。
     */
    List<Skill> selectAllPublic();

    /**
     * 根据 ID 查询单个 Skill。
     */
    Skill selectById(@Param("id") Long id);

    /**
     * 将指定 Skill 的下载量自增 1。
     */
    int incrementDownloads(@Param("id") Long id);

    /**
     * 查询用户已安装的 Skill 列表（按安装时间倒序）。
     */
    List<Skill> selectInstalledByUserId(@Param("userId") Integer userId);

    /**
     * 插入一条 Skill 安装记录。
     */
    int insertInstall(SkillInstall record);

    /**
     * 根据 skillId 与 userId 检查是否已安装。
     */
    SkillInstall selectInstallBySkillIdAndUserId(@Param("skillId") Long skillId,
                                                  @Param("userId") Integer userId);
}
