package com.aitdc.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.aitdc.config.datasource.AiTdcDataSource;
import com.aitdc.model.Kb;

@Mapper
@AiTdcDataSource
public interface KbMapper {

    int insert(Kb kb);

    Kb selectById(@Param("id") Long id);

    List<Kb> selectPublic();

    List<Kb> selectByOwner(@Param("ownerId") Integer ownerId);

    /** admin 用：全量知识库（未删除） */
    List<Kb> selectAll();

    /**
     * 非 admin 用户可见知识库：public + 本人个人库 + 部门链上的部门库。
     *
     * @param ownerId 用户 id
     * @param deptIds 用户可见部门节点集合（自身节点 + 祖先链），可为空
     */
    List<Kb> selectAvailableForUser(@Param("ownerId") Integer ownerId, @Param("deptIds") List<Integer> deptIds);

    /** 更新名称与描述（管理权限由 Service 层校验后调用） */
    int updateName(@Param("id") Long id, @Param("name") String name, @Param("description") String description);

    /** 逻辑删除（管理权限由 Service 层校验后调用） */
    int softDelete(@Param("id") Long id);

    /** 修复存量库类型标记（如示例库 kb_type） */
    int updateKbType(@Param("id") Long id, @Param("kbType") String kbType);
}
