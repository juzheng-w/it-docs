package com.tyeeli.it.docs.service;

import com.tyeeli.it.docs.dto.SyncRunResultDTO;
import com.tyeeli.it.docs.dto.SyncSourceDTO;
import com.tyeeli.it.docs.dto.SyncSourceSaveRequest;

import java.util.List;

/**
 * 知识库同步：管理员配置页面链接，后端到点自己打开页面并写入文档。
 */
public interface KbSyncService {

    List<SyncSourceDTO> list();

    SyncSourceDTO create(SyncSourceSaveRequest req, String operator);

    SyncSourceDTO update(Long id, SyncSourceSaveRequest req, String operator);

    /** 只删配置，不删已经导入的文档。 */
    void delete(Long id);

    /** 立刻同步一条。页面打不开时记失败并抛出业务异常。 */
    SyncRunResultDTO runNow(Long id, String operator);

    /** 定时任务调用：只跑到期且启用的源。单条失败不影响其他源。 */
    void runDue();
}
