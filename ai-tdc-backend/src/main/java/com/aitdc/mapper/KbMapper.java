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

    List<Kb> selectAvailableForUser(@Param("ownerId") Integer ownerId);

    int updateName(@Param("id") Long id, @Param("name") String name, @Param("description") String description);

    int softDelete(@Param("id") Long id, @Param("ownerId") Integer ownerId);
}
