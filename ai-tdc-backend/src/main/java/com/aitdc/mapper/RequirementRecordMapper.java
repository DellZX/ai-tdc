package com.aitdc.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.aitdc.config.datasource.AiTdcDataSource;
import com.aitdc.model.RequirementRecord;

/**
 * 需求单提交记录 Mapper，对应 ai_td_requirement_record 表（单表）。
 *
 * @author ai-tdc
 * @date 2026-10-21
 */
@Mapper
@AiTdcDataSource
public interface RequirementRecordMapper {

    int insert(RequirementRecord record);

    /** 按状态查询（二期轮询扫描 PENDING 用），按创建时间升序 */
    List<RequirementRecord> selectByStatus(@Param("status") String status);

    /** 按会话查询用户的提交记录（驳回续聊/状态查询兜底） */
    List<RequirementRecord> selectByConversationId(@Param("conversationId") String conversationId);

    /** 审批结果回写：状态单向推进（PENDING→APPROVED/REJECTED），驳回时同步回填理由 */
    int updateApprovalResult(@Param("id") Long id,
                              @Param("status") String status,
                              @Param("rejectReason") String rejectReason);
}
