package com.aitdc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 新增/更新用户画像事实请求体。
 *
 * @author ai-tdc
 * @date 2026-09-08
 */
public class UserProfileFactParam {

    @NotBlank(message = "fact_key不能为空")
    @Size(max = 100, message = "fact_key过长")
    private String factKey;

    @NotBlank(message = "fact_value不能为空")
    @Size(max = 500, message = "fact_value过长")
    private String factValue;

    @Pattern(regexp = "stable|dynamic", message = "fact_type只能是stable或dynamic")
    private String factType = "stable";

    public String getFactKey() {
        return factKey;
    }

    public void setFactKey(String factKey) {
        this.factKey = factKey;
    }

    public String getFactValue() {
        return factValue;
    }

    public void setFactValue(String factValue) {
        this.factValue = factValue;
    }

    public String getFactType() {
        return factType;
    }

    public void setFactType(String factType) {
        this.factType = factType;
    }
}
