package com.aitdc.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.aitdc.config.datasource.AiTdcDataSource;
import com.aitdc.model.RagDocument;

@Mapper
@AiTdcDataSource
public interface RagDocumentMapper {

    int insert(RagDocument doc);

    int batchInsert(@Param("list") List<RagDocument> docs);

    List<RagDocument> selectByKbId(@Param("kbId") Long kbId);

    List<RagDocument> selectByKbIds(@Param("kbIds") List<Long> kbIds, @Param("limit") int limit);

    int deleteById(@Param("id") Long id, @Param("ownerId") Integer ownerId);

    int deleteByKbId(@Param("kbId") Long kbId);

    long countByKbId(@Param("kbId") Long kbId);

    long countByKbIds(@Param("kbIds") List<Long> kbIds);

    List<String> listSourcesByKbId(@Param("kbId") Long kbId);
}
