package com.aitdc.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.aitdc.config.datasource.AiTdcDataSource;
import com.aitdc.model.AgentMemory;

/**
 * Agent 经验规则 Mapper。
 *
 * @author ai-tdc
 * @date 2026-09-15
 */
@Mapper
@AiTdcDataSource
public interface AgentMemoryMapper {

    /** 新增经验规则 */
    int insert(AgentMemory record);

    /** 按状态查询（updated_at 倒序，管理页展示用） */
    List<AgentMemory> selectByStatus(@Param("status") String status);

    /** 查询全部非废弃规则（updated_at 倒序） */
    List<AgentMemory> selectAllActive();

    /** 按标题查询（自省落库前查重） */
    AgentMemory selectByTitle(@Param("title") String title);

    /** 按 id 查询 */
    AgentMemory selectById(@Param("id") Long id);

    /** 状态流转（draft→active / active→archived） */
    int updateStatus(@Param("id") Long id, @Param("status") String status);

    /** 编辑规则内容 */
    int updateContent(@Param("id") Long id, @Param("title") String title,
                      @Param("content") String content, @Param("triggerDesc") String triggerDesc);

    /** 物理删除（草稿可直接丢弃） */
    int deleteById(@Param("id") Long id);
}
