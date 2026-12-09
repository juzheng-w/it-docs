package com.tyeeli.it.docs.dto;

import io.swagger.annotations.ApiModel;
import io.swagger.annotations.ApiModelProperty;
import lombok.Data;

/**
 * 新增或修改知识库同步源
 */
@Data
@ApiModel(value = "SyncSourceSaveRequest", description = "知识库同步源")
public class SyncSourceSaveRequest {

    @ApiModelProperty(value = "显示名称", required = true, example = "WMS 同步 ERP 报错")
    private String name;

    @ApiModelProperty(value = "WorkBuddy 知识库页面链接", required = true)
    private String pageUrl;

    @ApiModelProperty(value = "是否启用，缺省为启用")
    private Boolean enabled;

    @ApiModelProperty(value = "间隔分钟数：0 仅手动，60 每小时，1440 每天", required = true, example = "1440")
    private Integer intervalMinutes;
}
