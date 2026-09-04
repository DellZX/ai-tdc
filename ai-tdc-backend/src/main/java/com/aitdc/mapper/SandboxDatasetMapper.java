package com.aitdc.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.aitdc.config.datasource.AiTdcDataSource;
import com.aitdc.model.SandboxDataset;

/**
 * 数据沙箱数据集 Mapper。
 *
 * @author ai-tdc
 * @date 2026-09-04
 */
@Mapper
@AiTdcDataSource
public interface SandboxDatasetMapper {

    /**
     * 插入一个数据集。
     */
    int insert(SandboxDataset record);

    /**
     * 按 ID 查询数据集。
     */
    SandboxDataset selectById(@Param("id") Long id);

    /**
     * 按名称查询数据集（未删除）。
     */
    SandboxDataset selectByName(@Param("name") String name);

    /**
     * 查询全部数据集（未删除，按创建时间倒序）。
     */
    List<SandboxDataset> selectAll();

    /**
     * 逻辑删除数据集。
     */
    int softDelete(@Param("id") Long id);
}