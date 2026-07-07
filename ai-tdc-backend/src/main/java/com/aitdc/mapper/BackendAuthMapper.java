package com.aitdc.mapper;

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
}
