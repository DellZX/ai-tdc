package com.aitdc.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.aitdc.config.datasource.AiTdcDataSource;
import com.aitdc.model.SandboxRecord;

/**
 * 数据沙箱数据行 Mapper。
 *
 * @author ai-tdc
 * @date 2026-09-04
 */
@Mapper
@AiTdcDataSource
public interface SandboxRecordMapper {

    /**
     * 插入一条数据行。
     */
    int insert(SandboxRecord record);

    /**
     * 批量插入数据行（附件大表落库用，调用方按批切分控制单条 SQL 大小）。
     */
    int insertBatch(@Param("datasetId") Long datasetId, @Param("list") List<String> contentJsonList);

    /**
     * 按数据集 ID 查询全部数据行（按创建时间倒序）。
     */
    List<SandboxRecord> selectByDatasetId(@Param("datasetId") Long datasetId);

    /**
     * 按数据集 ID 物理删除数据行（删除数据集时级联清理）。
     */
    int deleteByDatasetId(@Param("datasetId") Long datasetId);
}