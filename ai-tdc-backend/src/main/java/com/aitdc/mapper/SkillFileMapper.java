package com.aitdc.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.aitdc.config.datasource.AiTdcDataSource;
import com.aitdc.model.SkillFile;

/**
 * Skill 文件内容 Mapper,对应 ai_td_skill_file 表。
 *
 * <p>存储 ZIP 解压后的每个文件,支持批量插入与按 skill_id 查询。</p>
 *
 * @author ai-tdc
 * @date 2026-08-03
 */
@Mapper
@AiTdcDataSource
public interface SkillFileMapper {

    /**
     * 批量插入文件记录。
     *
     * @param files 文件列表
     * @return 插入条数
     */
    int batchInsert(@Param("files") List<SkillFile> files);

    /**
     * 按 skill_id 查询所有文件(不含 BLOB content,只取元数据与文本)。
     *
     * @param skillId Skill 主键
     * @return 文件列表
     */
    List<SkillFile> selectBySkillId(@Param("skillId") Long skillId);

    /**
     * 按 skill_id + 相对路径精确查询单个文件(含 content_text)。
     *
     * <p>供 readSkillFile 按 SKILL.md 正文引用的路径读取 L3 附件,防止模型凭猜测传错路径。</p>
     *
     * @param skillId      Skill 主键
     * @param relativePath 包内相对路径(如 references/play-log-tables.md)
     * @return 匹配的文件;无则 null
     */
    SkillFile selectBySkillIdAndPath(@Param("skillId") Long skillId,
                                     @Param("relativePath") String relativePath);

    /**
     * 按 skill_id 查询所有文件(含 BLOB content,用于下载打包)。
     *
     * @param skillId Skill 主键
     * @return 文件列表(含二进制内容)
     */
    List<SkillFile> selectWithContentBySkillId(@Param("skillId") Long skillId);

    /**
     * 按 skill_id 删除所有文件。
     *
     * @param skillId Skill 主键
     * @return 删除条数
     */
    int deleteBySkillId(@Param("skillId") Long skillId);
}
