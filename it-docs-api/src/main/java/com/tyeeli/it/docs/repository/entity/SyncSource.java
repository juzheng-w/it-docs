package com.tyeeli.it.docs.repository.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

/**
 * 知识库同步源：管理员配置的页面链接，由后端到点自己打开并写入文档。
 */
@Data
@TableName("it_sync_source")
public class SyncSource {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 显示名称 */
    private String name;

    /** 知识库页面链接 */
    private String pageUrl;

    /** 1 启用 / 0 停用 */
    private Integer enabled;

    /**
     * 间隔分钟数。0 仅手动，60 每小时，1440 每天。
     */
    private Integer intervalMinutes;

    private Date lastRunAt;

    /** SUCCESS / FAILED / RUNNING */
    private String lastStatus;

    /** 上次结果说明 */
    private String lastMessage;

    private String createdBy;

    private String updatedBy;

    private Date createdAt;

    private Date updatedAt;
}
