package com.aitdc.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.aitdc.config.datasource.AiTdcDataSource;
import com.aitdc.model.UserProfileFact;

/**
 * 用户画像 Mapper，对应 ai_td_user_profile 表（PostgreSQL）。
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
@Mapper
@AiTdcDataSource
public interface UserProfileMapper {

    int insert(UserProfileFact record);

    /** 查询用户全部有效画像：stable 在前，同类型内按 use_count/updated_at 降序 */
    List<UserProfileFact> selectByUserId(@Param("userId") Integer userId);

    /** 按 (user_id, fact_key) 查唯一有效记录（upsert 前置查询） */
    UserProfileFact selectByKey(@Param("userId") Integer userId, @Param("factKey") String factKey);

    /** 更新事实内容与类型 */
    int updateFact(@Param("id") Long id, @Param("factValue") String factValue,
                   @Param("factType") String factType);

    /** 注入提示词时累加使用次数（动态画像排序依据） */
    int increaseUseCount(@Param("id") Long id);

    /** 按 id 逻辑删除（校验属主） */
    int deleteByIdAndUser(@Param("id") Long id, @Param("userId") Integer userId);

    /** 动态画像裁剪：保留 use_count/updated_at 最新的 keepCount 条，其余逻辑删除 */
    int trimDynamicFacts(@Param("userId") Integer userId, @Param("keepCount") int keepCount);
}
