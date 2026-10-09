package com.aitdc.mapper;

import java.util.List;
import java.util.Map;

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

    /**
     * 按知识库列出每个文件的元信息(文件名、分块数、总字符数、首块创建时间)
     * 用于知识库详情页文档列表展示
     */
    List<Map<String, Object>> listDocMetaByKbId(@Param("kbId") Long kbId);

    /**
     * 按文件名拉取该文件所有分块(按 chunk_index 排序),用于查看/下载文档全文
     */
    List<RagDocument> selectByKbIdAndFileName(@Param("kbId") Long kbId, @Param("fileName") String fileName);

    /**
     * 按文件名删除该文件的所有分块
     */
    int deleteByKbIdAndFileName(@Param("kbId") Long kbId, @Param("fileName") String fileName);

    /**
     * 按文件名统计分块数(种子库刷新后返回灌入的分块量,数分块数合理)
     */
    Long countByKbIdAndFileName(@Param("kbId") Long kbId, @Param("fileName") String fileName);
}
