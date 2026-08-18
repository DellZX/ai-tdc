package com.aitdc.mapper;

import java.util.Collection;
import java.util.List;

import com.aitdc.config.datasource.TdcDataSource;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.aitdc.model.BackendAuth;

/**
 * Mapper for backend_auth table.
 *
 * @author ai-tdc
 * @date 2026-07-03
 */
@Mapper
@TdcDataSource
public interface BackendAuthMapper {

    /**
     * Query an auth by its primary key.
     *
     * @param id auth id
     * @return matching auth, or null
     */
    BackendAuth selectById(Integer id);

    /**
     * Query auths by item id and type.
     *
     * @param itemId referenced menu or operation id
     * @param type auth type (1=MENU, 2=OPERATION)
     * @return list of matching auths
     */
    List<BackendAuth> selectByItemIdAndType(@Param("itemId") Integer itemId,
                                            @Param("type") Integer type);

    /**
     * 批量按主键 id IN 查询 auth 列表。
     * 用于把 user_auth / group_auth / role_auth 三条链路收集到的 authId 集合
     * 一次性回填成 BackendAuth 对象,避免循环单查 selectById。
     *
     * @param ids auth id 集合;为空时返回空列表(避免 SQL IN () 语法错误)
     * @return 命中的 auth 列表
     */
    List<BackendAuth> selectByIds(Collection<Integer> ids);
}
