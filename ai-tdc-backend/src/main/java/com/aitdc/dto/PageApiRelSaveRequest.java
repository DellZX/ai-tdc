package com.aitdc.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 页面接口映射保存请求：全量覆盖某页面的关联接口列表。
 *
 * @author ai-tdc
 * @date 2026-10-22
 */
public record PageApiRelSaveRequest(
        /** 前端路由路径 */
        @NotBlank @Size(max = 200) String pageRoute,
        /** 该页面关联的接口清单（全量覆盖） */
        @NotNull @Valid List<Item> apis) {

    /** 单个接口项：path + http_method */
    public record Item(
            @NotBlank @Size(max = 512) String apiPath,
            @NotBlank @Size(max = 8) String httpMethod) {
    }
}
