package com.tyeeli.it.docs.repository.impl;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.tyeeli.it.docs.repository.SyncSourceRepository;
import com.tyeeli.it.docs.repository.entity.SyncSource;
import com.tyeeli.it.docs.repository.mapper.SyncSourceMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * 知识库同步源数据访问。单表 CRUD，不写 XML。
 */
@Repository
@RequiredArgsConstructor
public class SyncSourceRepositoryImpl implements SyncSourceRepository {

    private final SyncSourceMapper mapper;

    @Override
    public List<SyncSource> listAll() {
        QueryWrapper<SyncSource> qw = new QueryWrapper<SyncSource>();
        qw.orderByAsc("id");
        return mapper.selectList(qw);
    }

    @Override
    public SyncSource findById(Long id) {
        return id == null ? null : mapper.selectById(id);
    }

    @Override
    public SyncSource findByPageUrl(String pageUrl, Long excludeId) {
        if (StrUtil.isBlank(pageUrl)) {
            return null;
        }
        QueryWrapper<SyncSource> qw = new QueryWrapper<SyncSource>();
        qw.eq("page_url", pageUrl.trim());
        if (excludeId != null) {
            qw.ne("id", excludeId);
        }
        qw.last("LIMIT 1");
        return mapper.selectOne(qw);
    }

    @Override
    public void insert(SyncSource source) {
        mapper.insert(source);
    }

    @Override
    public void update(SyncSource source) {
        mapper.updateById(source);
    }

    @Override
    public void deleteById(Long id) {
        mapper.deleteById(id);
    }
}
