package com.tyeeli.it.docs.dto;

import io.swagger.annotations.ApiModel;
import io.swagger.annotations.ApiModelProperty;
import lombok.Data;

import java.util.Date;

/**
 * 知识库同步源（管理界面列表）
 */
@Data
@ApiModel(value = "SyncSourceDTO", description = "知识库同步源")
public class SyncSourceDTO {

    @ApiModelProperty(value = "主键")
    private Long id;

    @ApiModelProperty(value = "显示名称", example = "WMS 同步 ERP 报错")
    private String name;

    @ApiModelProperty(value = "页面链接")
    private String pageUrl;

    @ApiModelProperty(value = "是否启用")
    private Boolean enabled;

    @ApiModelProperty(value = "间隔分钟数：0 仅手动，60 每小时，1440 每天", example = "1440")
    private Integer intervalMinutes;

    @ApiModelProperty(value = "上次执行时间")
    private Date lastRunAt;

    @ApiModelProperty(value = "上次状态：SUCCESS / FAILED / RUNNING")
    private String lastStatus;

    @ApiModelProperty(value = "上次结果说明")
    private String lastMessage;
}
