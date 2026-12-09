package com.tyeeli.it.docs.repository.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tyeeli.it.docs.repository.entity.SyncSource;
import org.apache.ibatis.annotations.Mapper;

/**
 * it_sync_source 映射，单表 CRUD，无自定义 SQL。
 */
@Mapper
public interface SyncSourceMapper extends BaseMapper<SyncSource> {
}
