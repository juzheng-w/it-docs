package com.tyeeli.it.docs.dto;

import io.swagger.annotations.ApiModel;
import io.swagger.annotations.ApiModelProperty;
import lombok.Data;

/**
 * 一次同步的计数。页面打不开时接口直接报错，这里只统计已经解析出来的条目。
 */
@Data
@ApiModel(value = "SyncRunResultDTO", description = "一次知识库同步的结果")
public class SyncRunResultDTO {

    @ApiModelProperty(value = "新写入的条数")
    private int created;

    @ApiModelProperty(value = "按页面内容更新的条数")
    private int updated;

    @ApiModelProperty(value = "内容没变、跳过的条数")
    private int unchanged;

    @ApiModelProperty(value = "本地改过、未覆盖的条数")
    private int skippedLocal;

    @ApiModelProperty(value = "单条失败的条数")
    private int failed;

    @ApiModelProperty(value = "给人看的结果说明")
    private String message;
}
