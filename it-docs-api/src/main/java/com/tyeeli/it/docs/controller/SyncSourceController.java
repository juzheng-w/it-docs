package com.tyeeli.it.docs.controller;

import com.tyeeli.it.docs.common.Constants;
import com.tyeeli.it.docs.common.Result;
import com.tyeeli.it.docs.config.AuthContext;
import com.tyeeli.it.docs.config.RequireRole;
import com.tyeeli.it.docs.dto.SyncRunResultDTO;
import com.tyeeli.it.docs.dto.SyncSourceDTO;
import com.tyeeli.it.docs.dto.SyncSourceSaveRequest;
import com.tyeeli.it.docs.service.KbSyncService;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 知识库同步配置（仅 ADMIN）。任务在本系统后端执行，到点自己打开已配置的页面。
 */
@Api(tags = "07. 系统设置", description = "知识库页面定时同步。只支持 WorkBuddy 知识库页面，任务在本系统后端执行")
@RestController
@RequestMapping("/api/settings/sync-sources")
@RequiredArgsConstructor
@RequireRole(Constants.ROLE_ADMIN)
public class SyncSourceController {

    private final KbSyncService kbSyncService;

    @ApiOperation(value = "同步源列表", notes = "含上次执行时间和结果。失败：403 非管理员。")
    @GetMapping
    public Result<List<SyncSourceDTO>> list() {
        return Result.ok(kbSyncService.list());
    }

    @ApiOperation(value = "新增同步源",
            notes = "间隔只允许 0（仅手动）、60（每小时）、1440（每天）。只接受 WorkBuddy 知识库域名。\n\n"
                    + "失败：400 名称、链接或间隔不合法；403 非管理员。")
    @PostMapping
    public Result<SyncSourceDTO> create(@RequestBody SyncSourceSaveRequest req) {
        return Result.ok(kbSyncService.create(req, AuthContext.require().username));
    }

    @ApiOperation(value = "修改同步源", notes = "失败：400 参数不合法；404 不存在；403 非管理员。")
    @PutMapping("/{id}")
    public Result<SyncSourceDTO> update(@PathVariable Long id, @RequestBody SyncSourceSaveRequest req) {
        return Result.ok(kbSyncService.update(id, req, AuthContext.require().username));
    }

    @ApiOperation(value = "删除同步源", notes = "只删这条配置，不删已经导入的文档。失败：404 不存在；403 非管理员。")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        kbSyncService.delete(id);
        return Result.ok();
    }

    @ApiOperation(value = "立即同步",
            notes = "不等间隔，马上打开页面并写入。本地改过的文档不会被覆盖。\n\n"
                    + "失败：400 页面打不开或不是知识库页面；404 不存在；403 非管理员。")
    @PostMapping("/{id}/run")
    public Result<SyncRunResultDTO> run(@PathVariable Long id) {
        return Result.ok(kbSyncService.runNow(id, AuthContext.require().username));
    }
}
