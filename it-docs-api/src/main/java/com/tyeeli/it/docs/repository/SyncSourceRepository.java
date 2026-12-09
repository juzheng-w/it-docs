package com.tyeeli.it.docs.repository;

import com.tyeeli.it.docs.repository.entity.SyncSource;

import java.util.List;

/**
 * 知识库同步源数据访问。只做读写，不判断该不该同步。
 */
public interface SyncSourceRepository {

    List<SyncSource> listAll();

    SyncSource findById(Long id);

    /** 同一链接不重复配置。excludeId 用于编辑时排除自己。 */
    SyncSource findByPageUrl(String pageUrl, Long excludeId);

    void insert(SyncSource source);

    void update(SyncSource source);

    void deleteById(Long id);
}
